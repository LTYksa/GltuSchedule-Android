package com.ltyksa.gltuschedule.notification

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderScheduleRulesTest {
    @Test
    fun `pre-class section range includes overlapping multi-section courses`() {
        assertTrue(ClassReminderScheduler.isInReminderSections(3, 5, 4, 6, 13))
        assertFalse(ClassReminderScheduler.isInReminderSections(1, 2, 3, 6, 13))
        assertTrue(ClassReminderScheduler.isInReminderSections(10, 13, 10, 0, 13))
    }

    @Test
    fun `in-class lead is clamped to class start when it exceeds class duration`() {
        assertEquals(
            1_000L,
            ClassReminderScheduler.inClassReminderAt(
                startMillis = 1_000L,
                endMillis = 10_000L,
                mode = ReminderPreference.IN_CLASS_BEFORE_END,
                leadMinutes = 60,
            ),
        )
    }

    @Test
    fun `daily reminder uses today's time only when it is still ahead`() {
        val now = LocalDateTime.of(2026, 10, 6, 20, 30)
        assertEquals(LocalDateTime.of(2026, 10, 6, 21, 0), ClassReminderScheduler.nextDailyTrigger(now, 21, 0))
        assertEquals(LocalDateTime.of(2026, 10, 7, 20, 0), ClassReminderScheduler.nextDailyTrigger(now, 20, 0))
    }
}
