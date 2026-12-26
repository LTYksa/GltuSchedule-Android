package com.ltyksa.gltuschedule.ui.schedule

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

internal const val WEEK_COUNT = 30

internal fun pageDates(firstMonday: LocalDate, weekStart: Int, page: Int): List<LocalDate> {
    val start = firstMonday.plusWeeks(page.toLong()).minusDays(if (weekStart == 7) 1 else 0)
    return List(7) { start.plusDays(it.toLong()) }
}

internal fun teachingWeek(firstMonday: LocalDate, date: LocalDate): Int =
    ChronoUnit.WEEKS.between(firstMonday, date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))).toInt() + 1
