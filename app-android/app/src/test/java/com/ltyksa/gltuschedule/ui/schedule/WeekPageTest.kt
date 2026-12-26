package com.ltyksa.gltuschedule.ui.schedule

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class WeekPageTest {
    private val first = LocalDate.of(2026, 9, 7)

    @Test fun sundayAndMakeupUseActualSourceWeek() {
        val days = pageDates(first, 7, 1)
        assertEquals(first.plusDays(6), days.first())
        assertEquals(1, teachingWeek(first, days.first()))
        assertEquals(2, teachingWeek(first, days.last()))
        assertEquals(3, teachingWeek(first, days.last().plusDays(2)))
    }

    @Test fun adjacentPagesDoNotOverlapOrMutateOnCancelledPreview() {
        val initial = pageDates(first, 1, 0)
        assertEquals(initial.last().plusDays(1), pageDates(first, 1, 1).first())
        assertEquals(initial, pageDates(first, 1, 0))
        assertEquals(30, teachingWeek(first, pageDates(first, 1, WEEK_COUNT - 1).last()))
    }
}
