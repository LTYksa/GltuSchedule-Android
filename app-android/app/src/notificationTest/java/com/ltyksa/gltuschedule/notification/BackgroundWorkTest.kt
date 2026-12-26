package com.ltyksa.gltuschedule.notification

import android.app.AlarmManager
import android.app.Application
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.room.Room
import com.ltyksa.gltuschedule.database.AppDatabase
import com.ltyksa.gltuschedule.repository.ScheduleRepository
import kotlinx.coroutines.runBlocking
import com.ltyksa.gltuschedule.campus.Exam
import com.ltyksa.gltuschedule.campus.ExamAlarm
import com.ltyksa.gltuschedule.widget.*
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BackgroundWorkTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java))

    @Test fun unchangedTimetableDoesNotRewriteRows() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
        try {
            val dao = db.timeSlotDao()
            val repo = ScheduleRepository(db.courseDao(), dao, db.holidayDao())
            repo.refreshTimeSlots()
            val slots = dao.getAll()
            assertTrue(slots.isNotEmpty())
            dao.upsertAll(listOf(slots.first().copy(name = "旧版本")))
            repo.refreshTimeSlots()
            assertEquals(slots, dao.getAll())
            db.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER reject_delete BEFORE DELETE ON time_slots " +
                    "BEGIN SELECT RAISE(ABORT, 'unexpected rewrite'); END"
            )
            repo.refreshTimeSlots()
        } finally {
            db.close()
        }
    }

    @Test fun noWidgetSkipsDataAndPreservesExamAlarm() {
        val start = LocalDateTime.now().plusDays(1).withNano(0)
        val exam = Exam("local", "key", "数学", start.toString(), start.plusHours(2).toString(), "101", "7")
        ExamAlarm.schedule(app, listOf(exam))
        val alarm = alarms.scheduledAlarms.single()
        assertEquals(exam.instant() - 30 * 60000L, alarm.triggerAtMs)
        WidgetDataHolder.source = WidgetDataSource { _, _ -> error("不应读取课表") }
        try {
            WidgetRefreshScheduler.schedule(app)
            assertEquals(alarm.operation, alarms.scheduledAlarms.single().operation)
        } finally {
            WidgetDataHolder.source = null
        }
    }

    @Test fun smallWidgetAloneKeepsOneFlipAlarm() {
        val manager = AppWidgetManager.getInstance(app)
        shadowOf(manager).bindAppWidgetId(42, ComponentName(app, ScheduleWidgetProviderSmall::class.java))
        WidgetDataHolder.source = WidgetDataSource { _, _ -> WidgetSchedule(1, emptyList()) }
        try {
            repeat(2) { WidgetRefreshScheduler.schedule(app) }
            val operation = alarms.scheduledAlarms.single().operation
            assertEquals(ScheduleWidgetProvider.ACTION_REFRESH, shadowOf(operation).savedIntent.action)
        } finally {
            WidgetDataHolder.source = null
        }
    }
}
