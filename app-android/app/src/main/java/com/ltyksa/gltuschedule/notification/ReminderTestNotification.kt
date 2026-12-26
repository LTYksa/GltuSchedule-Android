package com.ltyksa.gltuschedule.notification

import com.ltyksa.gltuschedule.R
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object ReminderTestNotification {
    const val NOTIFICATION_ID = 0x5C0_FF03
    const val ACTION_START = "com.ltyksa.gltuschedule.action.TEST_CLASS_START"
    const val ACTION_END = "com.ltyksa.gltuschedule.action.TEST_CLASS_END"

    private const val START_REQUEST_CODE = 0x5C0_FF04
    private const val END_REQUEST_CODE = 0x5C0_FF05
    private const val COURSE_NAME = "款客业概述"
    private const val LOCATION = "雁山校区2240"
    private const val SECTION = "第3-4节"
    private const val START_DELAY_MILLIS = 70_000L
    private const val CLASS_DURATION_MILLIS = 120_000L
    private val clockFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun send(context: Context) {
        ClassReminderScheduler.ensureChannel(context)
        cancel(context)

        val settings = ReminderPreference.settings(context)
        val now = System.currentTimeMillis()
        val startMillis = now + START_DELAY_MILLIS
        val endMillis = startMillis + CLASS_DURATION_MILLIS
        val startTime = Instant.ofEpochMilli(startMillis)
            .atZone(ZoneId.systemDefault())
            .format(clockFormatter)
        if (settings.notificationStyle != ReminderPreference.STYLE_PLAIN) {
            LiveCourseNotification.update(context, session(startMillis, endMillis, startTime), settings)
        } else {
            val courseName = ReminderLabelFormatter.course(COURSE_NAME, settings)
            val location = ReminderLabelFormatter.location(LOCATION, settings)
            val notification = Notification.Builder(context, ClassReminderScheduler.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_course_notification)
                .setColor(0xFF5364B8.toInt())
                .setContentTitle("测试通知 · $courseName")
                .setContentText("$SECTION · $startTime 开始 · $location")
                .setWhen(startMillis)
                .setAutoCancel(true)
                .setTimeoutAfter(endMillis - now)
                .build()
            context.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }

        schedule(context, ACTION_START, START_REQUEST_CODE, startMillis, startMillis, endMillis, startTime)
        schedule(context, ACTION_END, END_REQUEST_CODE, endMillis, startMillis, endMillis, startTime)
    }

    fun cancel(context: Context) {
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        listOf(
            ACTION_START to START_REQUEST_CODE,
            ACTION_END to END_REQUEST_CODE,
        ).forEach { (action, requestCode) ->
            val pendingIntent = pendingIntent(context, action, requestCode, PendingIntent.FLAG_NO_CREATE) ?: return@forEach
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
        LiveCourseNotification.cancel(context, NOTIFICATION_ID)
        ClassDndController.onClassEnd(context, NOTIFICATION_ID)
    }

    internal fun isTestAction(action: String?): Boolean = action == ACTION_START || action == ACTION_END

    private fun session(start: Long, end: Long, time: String) =
        LiveCourse(NOTIFICATION_ID, COURSE_NAME, LOCATION, time, start, end, preClass = true, preview = true, section = SECTION)

    internal fun showInClass(
        context: Context, startMillis: Long, endMillis: Long, startTime: String, receiver: BroadcastReceiver,
    ) {
        val settings = ReminderPreference.settings(context)
        if (settings.notificationStyle != ReminderPreference.STYLE_PLAIN) {
            LiveCourseNotification.update(context, session(startMillis, endMillis, startTime), settings, receiver = receiver)
            return
        }
        val now = System.currentTimeMillis()
        val remainingMinutes = ((endMillis - now + 59_999L) / 60_000L).toInt()
        val courseName = ReminderLabelFormatter.course(COURSE_NAME, settings)
        val location = ReminderLabelFormatter.location(LOCATION, settings)
        val rightText = ReminderLabelFormatter.slot(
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
            .setContentText("$SECTION · $rightText · $location")
            .setWhen(endMillis)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setOngoing(true)
            .setTimeoutAfter((endMillis - now).coerceAtLeast(1L))
            .build()
        context.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
    }

    private fun schedule(
        context: Context,
        action: String,
        requestCode: Int,
        triggerAtMillis: Long,
        startMillis: Long,
        endMillis: Long,
        startTime: String,
    ) {
        val pendingIntent = pendingIntent(
            context = context,
            action = action,
            requestCode = requestCode,
            flags = PendingIntent.FLAG_UPDATE_CURRENT,
            startMillis = startMillis,
            endMillis = endMillis,
            startTime = startTime,
        ) ?: return
        val alarmManager = context.getSystemService(AlarmManager::class.java)
        try {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        } catch (_: SecurityException) {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    }

    private fun pendingIntent(
        context: Context,
        action: String,
        requestCode: Int,
        flags: Int,
        startMillis: Long? = null,
        endMillis: Long? = null,
        startTime: String? = null,
    ): PendingIntent? =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, ReminderTestReceiver::class.java).apply {
                this.action = action
                startMillis?.let { putExtra(EXTRA_START_MILLIS, it) }
                endMillis?.let { putExtra(EXTRA_END_MILLIS, it) }
                startTime?.let { putExtra(EXTRA_START_TIME, it) }
            },
            flags or PendingIntent.FLAG_IMMUTABLE,
        )

    const val EXTRA_START_MILLIS = "test_start_millis"
    const val EXTRA_END_MILLIS = "test_end_millis"
    const val EXTRA_START_TIME = "test_start_time"
}

class ReminderTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!ReminderTestNotification.isTestAction(intent.action)) return
        if (intent.action == ReminderTestNotification.ACTION_END) {
            ReminderTestNotification.cancel(context)
            return
        }

        val startMillis = intent.getLongExtra(ReminderTestNotification.EXTRA_START_MILLIS, 0L)
        val endMillis = intent.getLongExtra(ReminderTestNotification.EXTRA_END_MILLIS, 0L)
        val startTime = intent.getStringExtra(ReminderTestNotification.EXTRA_START_TIME).orEmpty()
        if (startMillis <= 0L || endMillis <= System.currentTimeMillis()) return
        if (intent.action == ReminderTestNotification.ACTION_START) {
            ClassDndController.onClassStart(context, ReminderTestNotification.NOTIFICATION_ID)
        }
        ReminderTestNotification.showInClass(context, startMillis, endMillis, startTime, this)
    }
}
