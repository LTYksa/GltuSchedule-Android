// GLTU 课表 App —— 上课提醒调度器
//
// 设计：只为「未来 30 天」排精确闹钟（滚动窗口），由每日刷新闹钟续排。
// 这样用户随时改提醒时间（1–60 分钟）都能干净重排、不残留旧闹钟，闹钟数量也可控。
package com.ltyksa.gltuschedule.notification

import com.ltyksa.gltuschedule.R
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ltyksa.gltuschedule.data.GltuTimeTable
import com.ltyksa.gltuschedule.data.HolidayManager
import com.ltyksa.gltuschedule.data.HolidaySync
import com.ltyksa.gltuschedule.widget.WidgetRefreshScheduler
import com.ltyksa.gltuschedule.data.SemesterStore
import com.ltyksa.gltuschedule.database.AppDatabase
import com.ltyksa.gltuschedule.database.mapper.toDomain
import com.ltyksa.gltuschedule.model.Course
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

object ClassReminderScheduler {

    const val CHANNEL_ID = "class_reminder"
    const val NEXT_DAY_CHANNEL_ID = "next_day_class_reminder"

    private const val PREFS = "gltu_reminder_schedule"

    /** 排期窗口（天）。 */
    const val HORIZON_DAYS = 30

    private const val RC_BASE = 0x1000_0000
    private const val RC_TRANSITION_BASE = 0x3000_0000
    private const val DAILY_REFRESH_RC = 0x5C0_FF00
    const val ACTION_DAILY_MAINTENANCE = "com.ltyksa.gltuschedule.action.DAILY_MAINTENANCE"
    const val ACTION_CLASS_START = "com.ltyksa.gltuschedule.action.CLASS_START"
    const val ACTION_CLASS_END = "com.ltyksa.gltuschedule.action.CLASS_END"
    const val ACTION_CLASS_REMINDER = "com.ltyksa.gltuschedule.action.CLASS_REMINDER"
    const val ACTION_NEXT_DAY = "com.ltyksa.gltuschedule.action.NEXT_DAY_REMINDER"

    /** 上次排入的提醒请求码（用于下次精确清理，避免遍历整个码空间）。 */
    private const val KEY_SCHEDULED_CODES = "scheduled_reminder_codes"
    private const val KEY_TRANSITION_CODES = "scheduled_transition_codes"
    private const val KEY_ISLAND_NOTIFICATION_IDS = "scheduled_island_notification_ids"

    /** 每日后台维护时间（凌晨 3:30，此时一般插着电、连着 WiFi，且不打扰用户）。 */
    private const val DAILY_HOUR = 3
    private const val DAILY_MINUTE = 30

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "上课提醒",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "在上课前提醒你"
            enableVibration(true)
        }
        nm.createNotificationChannel(channel)
        nm.createNotificationChannel(
            NotificationChannel(
                NEXT_DAY_CHANNEL_ID,
                "次日课程提醒",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = "提醒你查看明天的课程安排" },
        )
    }

    /**
     * 请求码：**必须包含"哪门课"**。
     *
     * 为什么：`PendingIntent` 的匹配用的是 `Intent.filterEquals`，它**不比较 extras**。
     * 如果请求码只有「日期 + 提前分钟数」，同一天同一档提醒的多门课就会共用同一个
     * PendingIntent，后一节课的 `setExactAndAllowWhileIdle` 会把前一节的闹钟**顶掉**
     * ——表现为"一天只有最后一节课会响"。
     *
     * 位分配（共 27 位，不溢出 Int）：
     *   日期 9 位（epochDay % 512，滚动窗口只有 30 天，足够唯一）
     *   课程 12 位（课程 id 取模，避免撞车）
     *   分钟 6 位（1–60）
     */
    internal fun requestCode(date: LocalDate, minutesBefore: Int, courseSlot: Int): Int {
        val day = ((date.toEpochDay() % 512L).toInt() + 512) % 512
        val slot = courseSlot and 0x0FFF
        val minute = (minutesBefore - 1).coerceIn(0, 63)
        return RC_BASE + (((day shl 12) or slot) shl 6) + minute
    }

    /** 课程 → 12 位槽位。已落库的课用自增 id；未落库的用内容哈希兜底。 */
    internal fun courseSlot(course: Course): Int =
        if (course.id > 0L) {
            (course.id % 4096L).toInt()
        } else {
            "${course.name}|${course.dayOfWeek.value}|${course.startIndex}|${course.location}"
                .hashCode() and 0x0FFF
        }

    /** 读出上次排入的请求码。 */
    private fun loadScheduledCodes(context: Context): List<Int> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SCHEDULED_CODES, null) ?: return emptyList()
        return raw.split(',').mapNotNull { it.trim().toIntOrNull() }
    }

    private fun saveScheduledCodes(context: Context, codes: List<Int>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_SCHEDULED_CODES, codes.joinToString(","))
            .apply()
    }

    /** 精确取消上次排入的那批闹钟（比遍历整个码空间快几百倍）。 */
    private fun cancelScheduledCodes(context: Context) {
        val codes = loadScheduledCodes(context)
        if (codes.isEmpty()) return
        val am = context.getSystemService(AlarmManager::class.java)
        val baseIntent = Intent(context, ReminderReceiver::class.java)
        for (code in codes) {
            val pi = PendingIntent.getBroadcast(
                context, code, baseIntent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }
        saveScheduledCodes(context, emptyList())
    }

    private fun loadStoredCodes(context: Context, key: String): List<Int> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(key, null)
            ?.split(',')
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?: emptyList()

    private fun saveStoredCodes(context: Context, key: String, codes: List<Int>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(key, codes.joinToString(","))
            .apply()
    }

    private fun cancelTransitionAlarms(context: Context) {
        val codes = loadStoredCodes(context, KEY_TRANSITION_CODES)
        val am = context.getSystemService(AlarmManager::class.java)
        for (code in codes) {
            listOf(ACTION_CLASS_START, ACTION_CLASS_END, ACTION_CLASS_REMINDER).forEach { action ->
                val intent = Intent(context, CourseStatusReceiver::class.java).apply { this.action = action }
                val pi = PendingIntent.getBroadcast(
                    context,
                    code,
                    intent,
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
                ) ?: return@forEach
                am.cancel(pi)
                pi.cancel()
            }
        }
        saveStoredCodes(context, KEY_TRANSITION_CODES, emptyList())
    }

    private fun clearStaleNotifications(context: Context, keep: Set<Int> = emptySet()) {
        val manager = context.getSystemService(NotificationManager::class.java)
        val ids = loadStoredCodes(context, KEY_ISLAND_NOTIFICATION_IDS).toSet() - keep
        // Pending Shizuku bindings have no active notification yet.
        ids.forEach(IslandDispatch::cancel)
        manager.activeNotifications.filter { kotlin.math.abs(it.id) in ids }.forEach {
            LiveCourseNotification.cancel(context, kotlin.math.abs(it.id))
        }
        saveStoredCodes(context, KEY_ISLAND_NOTIFICATION_IDS, emptyList())
    }

    /**
     * 重排未来 [horizonDays] 天的提醒（先清上次排入的那批，再按当前设置重排）。
     * @return 实际排入的闹钟数
     */
    @Synchronized
    fun scheduleNext(
        context: Context,
        courses: List<Course>,
        firstWeekMonday: LocalDate,
        horizonDays: Int = HORIZON_DAYS,
    ): Int {
        // 精确清理上次排入的闹钟（换过"提前分钟数"也能清干净）
        cancelScheduledCodes(context)
        cancelTransitionAlarms(context)
        val settings = ReminderPreference.settings(context)
        if (!settings.enabled) {
            clearStaleNotifications(context)
            cancelNextDayAlarm(context)
            return 0
        }
        scheduleNextDayAlarm(context, settings.nextDayEnabled, settings.nextDayHour, settings.nextDayMinute)
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val am = context.getSystemService(AlarmManager::class.java)
        val usedCodes = ArrayList<Int>()
        val transitionCodes = ArrayList<Int>()
        val trackedIds = mutableSetOf<Int>()
        val activeIds = mutableSetOf<Int>()
        val live = settings.notificationStyle != ReminderPreference.STYLE_PLAIN
        var count = 0

        for (offset in 0 until horizonDays) {
            val date = today.plusDays(offset.toLong())
            // 被屏蔽的日子（法定节假日 / 校历假期 / 周末开关命中）不排提醒。
            // 补班日（调休上班的周末）在 isBlocked 里一律放行，不会被这里挡掉。
            if (HolidayManager.isBlocked(context, date)) continue

            // 调休（补课）感知：调休上班日上的是「它代替的那一天」的课，
            // 所以用 eff 的星期匹配课程、用 eff 所在的周次判断周次
            // （例如 10/11 周六补 10/8 周三 → 上的必须是第 6 周周三的课，而不是第 7 周周三的）。
            // 闹钟的**触发日期仍是 date**（那天才上课），requestCode 也仍按 date 编码，保证旧闹钟能取消掉。
            val eff = HolidayManager.effectiveDate(context, date)
            val week = weekOf(firstWeekMonday, eff)
            if (week < 1) continue
            val dayCourses = courses.filter { it.dayOfWeek == eff.dayOfWeek && it.occursOnWeek(week) }
            for (course in dayCourses) {
                val slot = GltuTimeTable.byIndex(course.startIndex) ?: continue
                val lastSlot = GltuTimeTable.byIndex(course.endIndex) ?: slot
                val start = runCatching { LocalTime.parse(slot.startTime) }.getOrNull() ?: continue
                val end = runCatching { LocalTime.parse(lastSlot.endTime) }.getOrNull() ?: continue
                val startMillis = ZonedDateTime.of(date, start, zone).toInstant().toEpochMilli()
                val endMillis = ZonedDateTime.of(date, end, zone).toInstant().toEpochMilli()
                val notificationId = occurrenceNotificationId(date, course)

                val reminderSectionMatch = isInReminderSections(
                    course.startIndex,
                    course.endIndex,
                    settings.preClassStartSection,
                    settings.preClassEndSection,
                    GltuTimeTable.slots.size,
                )
                val preClassMatch = settings.preClassEnabled && reminderSectionMatch
                val previousEnd = if (live && preClassMatch) dayCourses
                    .filter { it.endIndex < course.startIndex }
                    .maxOfOrNull { it.endIndex }
                    ?.let { GltuTimeTable.byIndex(it) }
                    ?.let { date.atTime(LocalTime.parse(it.endTime)).atZone(zone).toInstant().toEpochMilli() }
                    else null
                val preAt = preClassTrigger(startMillis, settings.preClassMinutes, previousEnd)
                val session = LiveCourse(
                    notificationId, course.name, course.location, slot.startTime, startMillis, endMillis, preClassMatch,
                    section = GltuTimeTable.rangeLabel(course.startIndex, course.endIndex),
                    teacher = course.teacher,
                )
                val inClassAtMillis = inClassReminderAt(
                    startMillis,
                    endMillis,
                    settings.inClassTimingMode,
                    settings.inClassLeadMinutes,
                )
                val shouldTrackClass = endMillis > System.currentTimeMillis() &&
                    ((live && preClassMatch) || settings.inClassEnabled || settings.dndEnabled)

                if (shouldTrackClass) {
                    trackedIds.add(notificationId)
                    val now = System.currentTimeMillis()
                    if (settings.dndEnabled && startMillis <= now) {
                        ClassDndController.onClassStart(context, notificationId)
                    }
                    if (live && ((preClassMatch && now in preAt until startMillis) ||
                            (settings.inClassEnabled && now >= inClassAtMillis))) {
                        activeIds.add(notificationId)
                        LiveCourseNotification.update(context, session, settings)
                    }
                    val actions = buildList {
                        if ((live && preClassMatch) || settings.dndEnabled ||
                            (settings.inClassEnabled && inClassAtMillis == startMillis)
                        ) add(ACTION_CLASS_START)
                        if (settings.inClassEnabled || settings.dndEnabled) add(ACTION_CLASS_END)
                        if (settings.inClassEnabled && inClassAtMillis in (startMillis + 1) until endMillis) {
                            add(ACTION_CLASS_REMINDER)
                        }
                    }
                    for (action in actions) {
                        val whenMillis = when (action) {
                            ACTION_CLASS_END -> endMillis
                            ACTION_CLASS_REMINDER -> inClassAtMillis
                            else -> startMillis
                        }
                        if (whenMillis <= now) continue
                        val transitionCode = if (action == ACTION_CLASS_REMINDER) {
                            inClassReminderRequestCode(date, course)
                        } else transitionRequestCode(date, course, action)
                        val transitionIntent = Intent(context, CourseStatusReceiver::class.java).apply {
                            this.action = action
                            session.putInto(this)
                        }
                        val transitionPi = PendingIntent.getBroadcast(
                            context,
                            transitionCode,
                            transitionIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                        setAlarm(am, whenMillis, transitionPi)
                        transitionCodes.add(transitionCode)
                    }
                    if (!live && settings.inClassEnabled && inClassAtMillis <= now) {
                        LiveCourseNotification.cancel(context, notificationId)
                        activeIds.add(notificationId)
                        val reminder = Intent(context, CourseStatusReceiver::class.java).setAction(ACTION_CLASS_REMINDER)
                        CourseStatusReceiver().onReceive(context, session.putInto(reminder))
                    }
                }

                if (preClassMatch && preAt > System.currentTimeMillis()) {
                    val m = settings.preClassMinutes
                    val code = requestCode(date, m, courseSlot(course))
                    val reminder = session.putInto(Intent(context, ReminderReceiver::class.java))
                        .putExtra(ReminderReceiver.EXTRA_ADVANCE, m)
                    val pi = PendingIntent.getBroadcast(
                        context, code, reminder,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                    )
                    setAlarm(am, preAt, pi)
                    usedCodes.add(code)
                    count++
                }
            }
        }
        saveScheduledCodes(context, usedCodes)
        saveStoredCodes(context, KEY_TRANSITION_CODES, transitionCodes)
        clearStaleNotifications(context, activeIds)
        saveStoredCodes(context, KEY_ISLAND_NOTIFICATION_IDS, trackedIds.toList())
        return count
    }

    private fun setAlarm(am: AlarmManager, triggerAtMillis: Long, pendingIntent: PendingIntent) {
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }

    /**
     * 立即取消所有已排的上课提醒（用户关闭提醒开关时调用）。
     */
    @Synchronized
    fun cancelAll(context: Context) {
        cancelScheduledCodes(context)
        cancelTransitionAlarms(context)
        clearStaleNotifications(context)
        cancelNextDayAlarm(context)
    }

    /** 精确闹钟权限是否可用（Android 12+ 可能被系统拒绝，导致提醒不准时）。 */
    fun canScheduleExactAlarms(context: Context): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return true
        val am = context.getSystemService(AlarmManager::class.java) ?: return false
        return am.canScheduleExactAlarms()
    }

    internal fun weekOf(firstWeekMonday: LocalDate, date: LocalDate): Int {
        val monday = date.minusDays((date.dayOfWeek.value - 1).toLong())
        val weeks = ChronoUnit.WEEKS.between(firstWeekMonday, monday)
        return (weeks + 1).toInt()
    }

    internal fun occurrenceNotificationId(date: LocalDate, course: Course): Int =
        ("${date.toEpochDay()}|${course.id}|${course.name}|${course.startIndex}".hashCode() and 0x7FFF_FFFF)
            .coerceAtLeast(1)

    internal fun transitionRequestCode(date: LocalDate, course: Course, action: String): Int {
        val state = if (action == ACTION_CLASS_START) 0 else 1
        val day = ((date.toEpochDay() % 512L).toInt() + 512) % 512
        val slot = courseSlot(course) and 0x0FFF
        return RC_TRANSITION_BASE + ((day shl 13) or (slot shl 1) or state)
    }

    internal fun inClassReminderRequestCode(date: LocalDate, course: Course): Int {
        val day = ((date.toEpochDay() % 512L).toInt() + 512) % 512
        return 0x4000_0000 + (day shl 12) + (courseSlot(course) and 0x0FFF)
    }

    internal fun isInReminderSections(
        courseStart: Int,
        courseEnd: Int,
        rangeStart: Int,
        rangeEnd: Int,
        totalSections: Int,
    ): Boolean {
        val end = if (rangeEnd <= 0) totalSections else rangeEnd.coerceAtMost(totalSections)
        val start = rangeStart.coerceIn(1, totalSections)
        return courseEnd >= start && courseStart <= end
    }

    internal fun preClassTrigger(start: Long, minutes: Int, previousEnd: Long?): Long =
        maxOf(start - minutes * 60_000L, previousEnd ?: Long.MIN_VALUE)

    internal fun inClassReminderAt(startMillis: Long, endMillis: Long, mode: Int, leadMinutes: Int): Long =
        if (mode == ReminderPreference.IN_CLASS_BEFORE_END) {
            maxOf(startMillis, endMillis - leadMinutes.coerceIn(0, 60) * 60_000L)
        } else startMillis

    internal fun nextDailyTrigger(now: java.time.LocalDateTime, hour: Int, minute: Int): java.time.LocalDateTime {
        var trigger = now.toLocalDate().atTime(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        if (!trigger.isAfter(now)) trigger = trigger.plusDays(1)
        return trigger
    }

    private fun nextDayPendingIntent(context: Context, flags: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            0x5C0_FF01,
            Intent(context, NextDayReminderReceiver::class.java).apply { action = ACTION_NEXT_DAY },
            flags or PendingIntent.FLAG_IMMUTABLE,
        )

    private fun scheduleNextDayAlarm(context: Context, enabled: Boolean, hour: Int, minute: Int) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val pendingIntent = nextDayPendingIntent(context, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        alarmManager.cancel(pendingIntent)
        if (!enabled) {
            pendingIntent.cancel()
            return
        }
        val now = ZonedDateTime.now()
        val trigger = nextDailyTrigger(now.toLocalDateTime(), hour, minute)
        setAlarm(alarmManager, trigger.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pendingIntent)
    }

    private fun cancelNextDayAlarm(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        val pendingIntent = nextDayPendingIntent(context, PendingIntent.FLAG_NO_CREATE) ?: return
        alarmManager.cancel(pendingIntent)
        pendingIntent.cancel()
    }

    fun scheduleNextDayOnly(context: Context) {
        val settings = ReminderPreference.settings(context)
        scheduleNextDayAlarm(context, settings.nextDayEnabled, settings.nextDayHour, settings.nextDayMinute)
    }

    // ---------------- 每日后台维护 ----------------

    /** 注册每天凌晨的维护闹钟（幂等）。 */
    fun scheduleDailyMaintenanceAlarm(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        val intent = Intent(context, DailyMaintenanceReceiver::class.java).apply {
            action = ACTION_DAILY_MAINTENANCE
        }
        val pi = PendingIntent.getBroadcast(
            context,
            DAILY_REFRESH_RC,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val next = ZonedDateTime.now()
            .plusDays(1)
            .withHour(DAILY_HOUR).withMinute(DAILY_MINUTE).withSecond(0).withNano(0)
        try {
            am.setInexactRepeating(
                AlarmManager.RTC_WAKEUP,
                next.toInstant().toEpochMilli(),
                AlarmManager.INTERVAL_DAY,
                pi,
            )
        } catch (_: Exception) {
            // 忽略；下次打开 App 会重新排
        }
    }
}

/** 闹钟触发：弹上课提醒。 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "课程"
        val location = intent.getStringExtra(EXTRA_LOCATION)
        val advance = intent.getIntExtra(EXTRA_ADVANCE, 0)
        val startTime = intent.getStringExtra(EXTRA_START_TIME) ?: ""
        val startMillis = intent.getLongExtra(EXTRA_START_MILLIS, 0L)
        val endMillis = intent.getLongExtra(EXTRA_END_MILLIS, 0L)
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)

        val settings = ReminderPreference.settings(context)
        if (!settings.preClassEnabled) return
        // 节假日屏蔽按课程发生日期判定，避免跨午夜触发时误用明天的日期。
        if (startMillis > 0L) {
            val classDate = java.time.Instant.ofEpochMilli(startMillis)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
            if (HolidayManager.isBlocked(context, classDate)) return
        }
        if (endMillis > 0L && endMillis <= System.currentTimeMillis()) return

        if (settings.notificationStyle != ReminderPreference.STYLE_PLAIN &&
            notificationId > 0 && startMillis > 0L && endMillis > startMillis
        ) {
            LiveCourseNotification.update(context, LiveCourse.from(intent), settings, receiver = this)
            return
        }

        val nm = context.getSystemService(NotificationManager::class.java)
        val displayTitle = ReminderLabelFormatter.course(title, settings)
        val displayLocation = ReminderLabelFormatter.location(location.orEmpty(), settings)
        val content = listOf("$startTime 开始", displayLocation).filter(String::isNotBlank).joinToString(" · ")
        val notification = Notification.Builder(context, ClassReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_course_notification)
            .setColor(0xFF5364B8.toInt())
            .setContentTitle("$advance 分钟后上课：$displayTitle")
            .setContentText(content)
            .setWhen(startMillis)
            .setAutoCancel(true)
            .build()
        nm.notify(notificationId.takeIf { it > 0 } ?: (System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
    }

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_LOCATION = "location"
        const val EXTRA_ADVANCE = "advance"
        const val EXTRA_START_TIME = "start_time"
        const val EXTRA_START_MILLIS = "start_millis"
        const val EXTRA_END_MILLIS = "end_millis"
        const val EXTRA_NOTIFICATION_ID = "notification_id"
    }
}

/** Posts the in-class state at the scheduled start and removes it at the scheduled end. */
class CourseStatusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        if (notificationId <= 0) return

        if (intent.action == ClassReminderScheduler.ACTION_CLASS_END) {
            LiveCourseNotification.cancel(context, notificationId)
            ClassDndController.onClassEnd(context, notificationId)
            return
        }
        val settings = ReminderPreference.settings(context)
        if (intent.action == LiveCourseNotification.TICK) {
            if (settings.notificationStyle != ReminderPreference.STYLE_PLAIN) {
                LiveCourseNotification.update(context, LiveCourse.from(intent), settings, refresh = true)
            }
            return
        }
        val isClassStart = intent.action == ClassReminderScheduler.ACTION_CLASS_START
        val isClassReminder = intent.action == ClassReminderScheduler.ACTION_CLASS_REMINDER
        if (!isClassStart && !isClassReminder) return
        if (isClassReminder && !settings.inClassEnabled) return

        val startMillis = intent.getLongExtra(EXTRA_START_MILLIS, 0L)
        val endMillis = intent.getLongExtra(EXTRA_END_MILLIS, 0L)
        val now = System.currentTimeMillis()
        if (startMillis > now || endMillis <= now) return
        if (isClassStart) ClassDndController.onClassStart(context, notificationId)
        if (settings.notificationStyle != ReminderPreference.STYLE_PLAIN) {
            LiveCourseNotification.update(context, LiveCourse.from(intent), settings, receiver = this)
            return
        }
        val courseName = ReminderLabelFormatter.course(intent.getStringExtra(EXTRA_TITLE).orEmpty(), settings)
        val location = ReminderLabelFormatter.location(intent.getStringExtra(EXTRA_LOCATION).orEmpty(), settings)
        if (settings.inClassEnabled) {
            val remainingMinutes = ((endMillis - now + 59_999L) / 60_000L).toInt()
            val detail = ReminderLabelFormatter.slot(
                settings.liveRightMode,
                courseName,
                location,
                "距离下课 $remainingMinutes 分钟",
                settings,
            )
            val notification = Notification.Builder(context, ClassReminderScheduler.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_course_notification)
                .setColor(0xFF5364B8.toInt())
                .setContentTitle("正在上课：$courseName")
                .setContentText(detail)
                .setWhen(endMillis)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setOngoing(true)
                .build()
            context.getSystemService(NotificationManager::class.java).notify(notificationId, notification)
        }
    }

    companion object {
        const val EXTRA_NOTIFICATION_ID = "notification_id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_LOCATION = "location"
        const val EXTRA_START_TIME = "start_time"
        const val EXTRA_START_MILLIS = "start_millis"
        const val EXTRA_END_MILLIS = "end_millis"
    }
}

/** Delivers the configured evening reminder and registers the next daily occurrence. */
class NextDayReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ClassReminderScheduler.ACTION_NEXT_DAY) return
        val pending = goAsync()
        Thread {
            try {
                val settings = ReminderPreference.settings(context)
                if (!settings.nextDayEnabled) return@Thread
                val courses = AppDatabase.getInstance(context).courseDao().getAllSync().map { it.toDomain() }
                val tomorrow = LocalDate.now().plusDays(1)
                if (!HolidayManager.isBlocked(context, tomorrow)) {
                    val effective = HolidayManager.effectiveDate(context, tomorrow)
                    val week = ClassReminderScheduler.weekOf(SemesterStore.firstWeekMonday(context), effective)
                    val nextCourses = courses.filter {
                        it.dayOfWeek == effective.dayOfWeek && week >= 1 && it.occursOnWeek(week)
                    }.sortedBy { GltuTimeTable.byIndex(it.startIndex)?.startTime.orEmpty() }
                    val first = nextCourses.firstOrNull()
                    if (first != null) {
                        val slot = GltuTimeTable.byIndex(first.startIndex)
                        val detail = buildString {
                            append("明天 ${nextCourses.size} 门课")
                            if (slot != null) append(" · 首节 ${slot.startTime} ${ReminderLabelFormatter.course(first.name, settings)}")
                            if (first.location.isNotBlank()) {
                                append(" · ${ReminderLabelFormatter.location(first.location, settings)}")
                            }
                        }
                        val notification = Notification.Builder(context, ClassReminderScheduler.NEXT_DAY_CHANNEL_ID)
                            .setSmallIcon(R.drawable.ic_course_notification)
                            .setColor(0xFF5364B8.toInt())
                            .setContentTitle("明日课程提醒")
                            .setContentText(detail)
                            .setAutoCancel(true)
                            .build()
                        context.getSystemService(NotificationManager::class.java)
                            .notify(NEXT_DAY_NOTIFICATION_ID, notification)
                    }
                }
            } catch (_: Exception) {
                // The next daily alarm is still registered below.
            } finally {
                ClassReminderScheduler.scheduleNextDayOnly(context)
                pending.finish()
            }
        }.start()
    }

    companion object {
        private const val NEXT_DAY_NOTIFICATION_ID = 0x5C0_FF02
    }
}

/**
 * 每日后台维护（凌晨 3:30 触发，**App 不打开也会跑**）：
 *  1. **自动同步节假日** —— 国务院办公厅通常在前一年 11 月发布次年安排，
 *     11/12 月若还没拿到次年数据就每 3 天重试一次；平时 7 天检查一次。
 *  2. 把未来 30 天的上课提醒补齐。
 *  3. 重新注册下一天的维护闹钟，形成自续（不依赖 App 启动）。
 */
class DailyMaintenanceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                // 1) 本地且要紧的：上课提醒续排（快，且不依赖网络）
                if (ReminderPreference.isEnabled(context)) {
                    val dao = AppDatabase.getInstance(context).courseDao()
                    val courses = dao.getAllSync().map { it.toDomain() }
                    if (courses.isNotEmpty()) {
                        ClassReminderScheduler.scheduleNext(
                            context,
                            courses,
                            SemesterStore.firstWeekMonday(context),
                        )
                    }
                }

                // 2) 先保证自续：排下一天的维护闹钟（放在联网步骤之前，避免被网络拖没）
                ClassReminderScheduler.scheduleDailyMaintenanceAlarm(context)

                // 3) 最后才联网同步节假日。
                //    广播接收器约 10 秒就会被系统掐断，所以开一个独立线程并**硬等 6 秒**：
                //    join 超时后照常 finish()，联网线程即使还在跑也不会拖垮接收器。
                //    （syncBlocking 内部的 budgetMs 只在两次请求之间检查，单次 OkHttp 调用
                //     最坏可阻塞 connect+read ≈ 11 秒，所以外面必须再加这道硬闸。）
                runCatching {
                    if (HolidaySync.shouldSync(context)) {
                        val worker = Thread {
                            runCatching { HolidaySync.syncBlocking(context, budgetMs = 5_000) }
                        }
                        worker.isDaemon = true
                        worker.start()
                        worker.join(6_000)
                    }
                }
            } catch (_: Exception) {
                // 忽略，下一次触发再续
            } finally {
                pending.finish()
            }
        }.start()
    }
}

/** Rebuilds reminder and class-state alarms after a device reboot or app replacement. */
class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                val courses = AppDatabase.getInstance(context)
                    .courseDao()
                    .getAllSync()
                    .map { it.toDomain() }
                ClassReminderScheduler.scheduleNext(
                    context,
                    courses,
                    SemesterStore.firstWeekMonday(context),
                )
                ClassReminderScheduler.scheduleDailyMaintenanceAlarm(context)
                WidgetRefreshScheduler.schedule(context)
            } catch (_: Exception) {
                // The next app start or daily maintenance can rebuild the alarms.
            } finally {
                pending.finish()
            }
        }.start()
    }
}
