package com.ltyksa.gltuschedule.notification

import com.ltyksa.gltuschedule.R
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import com.ltyksa.gltuschedule.MainActivity

internal const val STARTED_DURATION_MS = 15_000L

internal enum class CoursePhase { UPCOMING, STARTED, IN_CLASS, HIDDEN }

internal data class LiveCourse(
    val id: Int,
    val name: String,
    val location: String,
    val startTime: String,
    val start: Long,
    val end: Long,
    val preClass: Boolean,
    val preview: Boolean = false,
    val section: String = "",
    val teacher: String = "",
) {
    fun phase(now: Long, inClassAt: Long?): CoursePhase = when {
        end <= start || now >= end -> CoursePhase.HIDDEN
        now < start -> if (preClass) CoursePhase.UPCOMING else CoursePhase.HIDDEN
        inClassAt != null -> if (now >= inClassAt) CoursePhase.IN_CLASS else CoursePhase.HIDDEN
        preClass && now < start + STARTED_DURATION_MS -> CoursePhase.STARTED
        else -> CoursePhase.HIDDEN
    }

    fun progress(now: Long): Int =
        ((now - start).coerceAtLeast(0) * 100 / (end - start).coerceAtLeast(1)).coerceAtMost(100).toInt()

    fun putInto(intent: Intent) = intent.apply {
        putExtra(CourseStatusReceiver.EXTRA_NOTIFICATION_ID, id)
        putExtra(CourseStatusReceiver.EXTRA_TITLE, name)
        putExtra(CourseStatusReceiver.EXTRA_LOCATION, location)
        putExtra(CourseStatusReceiver.EXTRA_START_TIME, startTime)
        putExtra(CourseStatusReceiver.EXTRA_START_MILLIS, start)
        putExtra(CourseStatusReceiver.EXTRA_END_MILLIS, end)
        putExtra("pre_class_match", preClass)
        putExtra("course_preview", preview)
        putExtra("course_section", section)
        putExtra("course_teacher", teacher)
    }

    companion object {
        fun from(intent: Intent) = LiveCourse(
            intent.getIntExtra(CourseStatusReceiver.EXTRA_NOTIFICATION_ID, 0),
            intent.getStringExtra(CourseStatusReceiver.EXTRA_TITLE).orEmpty(),
            intent.getStringExtra(CourseStatusReceiver.EXTRA_LOCATION).orEmpty(),
            intent.getStringExtra(CourseStatusReceiver.EXTRA_START_TIME).orEmpty(),
            intent.getLongExtra(CourseStatusReceiver.EXTRA_START_MILLIS, 0),
            intent.getLongExtra(CourseStatusReceiver.EXTRA_END_MILLIS, 0),
            intent.getBooleanExtra("pre_class_match", true),
            intent.getBooleanExtra("course_preview", false),
            intent.getStringExtra("course_section").orEmpty(),
            intent.getStringExtra("course_teacher").orEmpty(),
        )
    }
}

internal object LiveCourseNotification {
    const val TICK = "com.ltyksa.gltuschedule.action.LIVE_TICK"

    private fun tick(context: Context, id: Int, course: LiveCourse? = null): PendingIntent? {
        val intent = Intent(context, CourseStatusReceiver::class.java).setAction(TICK)
        course?.putInto(intent)
        val flags = if (course == null) PendingIntent.FLAG_NO_CREATE else PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getBroadcast(context, id, intent, flags or PendingIntent.FLAG_IMMUTABLE)
    }

    fun cancel(context: Context, id: Int) {
        IslandDispatch.cancel(id)
        tick(context, id)?.cancel()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancel(id)
        manager.cancel(-id)
    }

    fun update(
        context: Context, course: LiveCourse, settings: ReminderSettings, refresh: Boolean = false,
        receiver: android.content.BroadcastReceiver? = null,
    ) {
        val now = System.currentTimeMillis()
        val inClassAt = when {
            course.preview -> course.start
            !settings.inClassEnabled -> null
            else -> ClassReminderScheduler.inClassReminderAt(
                course.start, course.end, settings.inClassTimingMode, settings.inClassLeadMinutes,
            )
        }
        val phase = course.phase(now, inClassAt)
        val manager = context.getSystemService(NotificationManager::class.java)
        val island = settings.notificationStyle == ReminderPreference.STYLE_ISLAND &&
            SuperIslandNotification.isSupported(context)
        // HyperOS may retain the old timer when an island changes phase under the same ID.
        val id = if (island && phase != CoursePhase.UPCOMING) -course.id else course.id
        if (refresh && manager.activeNotifications.none { it.id == id }) return
        if (course.preview && !refresh && settings.notificationStyle == ReminderPreference.STYLE_ISLAND) {
            if (island) SuperIslandNotification.ensureChannel(context)
            val issue = when {
                !manager.areNotificationsEnabled() -> "应用通知已关闭，请在系统设置中允许通知。"
                !island -> "系统未报告超级岛支持，已改用实时通知。"
                manager.getNotificationChannel(SuperIslandNotification.CHANNEL_ID)?.importance ==
                    NotificationManager.IMPORTANCE_NONE -> "「课程超级岛」通知类别已关闭，请在系统设置中开启。"
                else -> null
            }
            if (issue != null) {
                SuperIslandNotification.testStatus.value = issue
                if (island) return
            }
        }
        if (phase == CoursePhase.HIDDEN || !manager.areNotificationsEnabled()) {
            cancel(context, course.id)
            return
        }
        if (!refresh) {
            IslandDispatch.cancel(course.id)
            manager.cancel(-id)
        }
        val inClass = phase == CoursePhase.IN_CLASS
        val started = phase == CoursePhase.STARTED
        val deadline = when (phase) {
            CoursePhase.UPCOMING -> course.start
            CoursePhase.STARTED -> minOf(course.start + STARTED_DURATION_MS, course.end)
            else -> course.end
        }
        val remaining = deadline - now
        val minutes = (remaining + 59_999L) / 60_000L
        val title = ReminderLabelFormatter.course(course.name, settings)
        val location = ReminderLabelFormatter.location(course.location, settings)
        val status = when (phase) {
            CoursePhase.STARTED -> "已上课"
            CoursePhase.IN_CLASS -> if (island) {
                val end = java.time.Instant.ofEpochMilli(course.end).atZone(java.time.ZoneId.systemDefault())
                end.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")) + " 下课"
            } else "距下课 ${minutes} 分钟"
            else -> if (island) "即将上课" else "距上课 ${minutes} 分钟"
        }
        val right = ReminderLabelFormatter.slot(
            settings.liveRightMode, course.name, course.location, "${minutes}分", settings,
        )
        if (island && !course.preview) SuperIslandNotification.ensureChannel(context)
        val channel = if (island) SuperIslandNotification.CHANNEL_ID else ClassReminderScheduler.CHANNEL_ID
        val builder = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_course_notification)
            .setColor(0xFF5364B8.toInt())
            .setContentTitle(if (inClass) "正在上课：$title" else title)
            .setContentText(listOf(status, if (inClass) "" else course.startTime, location).filter(String::isNotBlank).joinToString(" · "))
            .setContentIntent(PendingIntent.getActivity(
                context, course.id, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ))
            .setTimeoutAfter(remaining)
        if (island) {
            val pending = receiver?.goAsync()
            val delivery = IslandDispatch.send(context.applicationContext, id, builder, course, phase, deadline, settings)
            delivery.invokeOnCompletion { pending?.finish() }
            // HyperOS drives its own timer. Reposting the focus card can collapse the island.
            return
        }
        builder.setCategory(Notification.CATEGORY_EVENT)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setWhen(deadline)
            .setShowWhen(!started)
            .setUsesChronometer(!started)
            .setChronometerCountDown(!started)
        val progress = course.progress(now)
        if (Build.VERSION.SDK_INT >= 36) {
            // Same extra as Builder.setRequestPromotedOngoing, which isn't public in SDK 36.0.
            builder.addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
            builder.setShortCriticalText(if (started) status else right.ifBlank { title })
            if (inClass) builder.setStyle(
                Notification.ProgressStyle()
                    .addProgressSegment(Notification.ProgressStyle.Segment(100))
                    .setProgress(progress)
                    .setStyledByProgress(true),
            )
        } else if (inClass) {
            builder.setProgress(100, progress, false)
        }
        val standard = builder.build()
        // Initial Android 16 builds require colorization for promotion. Later versions
        // reject it, so keep the standard form whenever it already qualifies.
        val notification = if (Build.VERSION.SDK_INT == 36 &&
            !standard.hasPromotableCharacteristics()
        ) {
            builder.setColorized(true).build().takeIf { it.hasPromotableCharacteristics() } ?: standard
        } else standard
        manager.notify(id, notification)
        // Only one non-wakeup refresh is pending. Boundary alarms handle start/end separately.
        if (!started && remaining > 60_000L) {
            val next = deadline - (minutes - 1) * 60_000L
            val alarm = context.getSystemService(AlarmManager::class.java)
            val pending = tick(context, course.id, course) ?: return
            try {
                alarm.setExact(AlarmManager.RTC, next, pending)
            } catch (_: SecurityException) {
                alarm.set(AlarmManager.RTC, next, pending)
            }
        }
    }
}
