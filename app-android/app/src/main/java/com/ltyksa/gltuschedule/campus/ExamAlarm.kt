package com.ltyksa.gltuschedule.campus

import com.ltyksa.gltuschedule.R
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ltyksa.gltuschedule.MainActivity
import com.ltyksa.gltuschedule.notification.ClassReminderScheduler

class ExamAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (
            intent.getStringExtra("owner") !=
                context.getSharedPreferences("campus", 0).getString("owner", "local")
        )
            return
        if (
            android.os.Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED
        )
            return
        val open =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat.Builder(context, "exams")
                .setSmallIcon(R.drawable.ic_course_notification)
                .setColor(0xFF5364B8.toInt())
                .setContentTitle("考试提醒 · " + intent.getStringExtra("subject"))
                .setContentText(intent.getStringExtra("detail"))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        NotificationManagerCompat.from(context)
            .notify("exam", intent.getIntExtra("id", 0), notification)
    }

    companion object {
        @Synchronized
        fun schedule(context: Context, exams: List<Exam>) {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            context
                .getSystemService(NotificationManager::class.java)
                ?.createNotificationChannel(
                    NotificationChannel("exams", "考试提醒", NotificationManager.IMPORTANCE_HIGH)
                )
            val prefs = context.getSharedPreferences("campus", 0)
            fun alarm(i: Int, exam: Exam? = null): PendingIntent {
                val intent = Intent(context, ExamAlarm::class.java)
                if (exam != null) {
                    intent
                        .putExtra("owner", exam.owner)
                        .putExtra("id", i)
                        .putExtra("subject", exam.subject)
                        .putExtra(
                            "detail",
                            listOf(
                                    exam.start.takeLast(5),
                                    exam.room,
                                    exam.seat.takeIf { it.isNotEmpty() }?.let { "座位 $it" },
                                )
                                .filterNotNull()
                                .joinToString(" · "),
                        )
                }
                return PendingIntent.getBroadcast(
                    context,
                    i,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            }
            repeat(prefs.getInt("scheduled", 0)) { am.cancel(alarm(it)) }
            var count = 0
            exams
                .filterNot { it.hidden || it.minutes < 0 }
                .sortedBy { it.start }
                .distinctBy { it.key }
                .forEach {
                    val whenMs = it.instant() - it.minutes * 60000L
                    if (whenMs <= System.currentTimeMillis()) return@forEach
                    val pi = alarm(count++, it)
                    if (ClassReminderScheduler.canScheduleExactAlarms(context)) {
                        try {
                            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
                            return@forEach
                        } catch (_: SecurityException) {
                            /* permission changed */
                        }
                    }
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
                }
            prefs.edit().putInt("scheduled", count).apply()
        }
    }
}
