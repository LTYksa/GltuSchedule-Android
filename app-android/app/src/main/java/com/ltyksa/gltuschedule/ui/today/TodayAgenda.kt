package com.ltyksa.gltuschedule.ui.today

import com.ltyksa.gltuschedule.campus.Exam
import com.ltyksa.gltuschedule.data.TimeSlot
import com.ltyksa.gltuschedule.model.Course
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

internal sealed interface TodayAgendaEntry {
    val startAt: LocalDateTime

    data class CourseEntry(
        val course: Course,
        override val startAt: LocalDateTime,
        val endAt: LocalDateTime,
    ) : TodayAgendaEntry

    data class ExamEntry(
        val exam: Exam,
        override val startAt: LocalDateTime,
        val endAt: LocalDateTime?,
    ) : TodayAgendaEntry
}

internal fun buildTodayAgenda(
    courses: List<Course>,
    exams: List<Exam>,
    slots: List<TimeSlot>,
    today: LocalDate,
    firstWeekMonday: LocalDate,
    effectiveDate: LocalDate,
    coursesBlocked: Boolean,
): List<TodayAgendaEntry> {
    val entries = ArrayList<TodayAgendaEntry>()
    val slotsByIndex = slots.associateBy(TimeSlot::index)
    val firstMonday = firstWeekMonday.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val sourceMonday = effectiveDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val week = (ChronoUnit.WEEKS.between(firstMonday, sourceMonday) + 1).toInt()

    if (!coursesBlocked && week > 0) {
        courses.asSequence()
            .filter { it.dayOfWeek == effectiveDate.dayOfWeek && it.occursOnWeek(week) }
            .forEach { course ->
                val startSlot = slotsByIndex[course.startIndex] ?: return@forEach
                val endSlot = slotsByIndex[course.endIndex] ?: startSlot
                val start = runCatching { LocalTime.parse(startSlot.startTime) }.getOrNull()
                    ?: return@forEach
                val end = runCatching { LocalTime.parse(endSlot.endTime) }.getOrNull()
                    ?: return@forEach
                entries.add(
                    TodayAgendaEntry.CourseEntry(
                        course = course,
                        startAt = LocalDateTime.of(today, start),
                        endAt = LocalDateTime.of(today, end),
                    ),
                )
            }
    }

    exams.forEach { exam ->
        val start = runCatching { LocalDateTime.parse(exam.start) }.getOrNull() ?: return@forEach
        if (start.toLocalDate() != today) return@forEach
        val end = exam.end.takeIf(String::isNotBlank)
            ?.let { raw -> runCatching { LocalDateTime.parse(raw) }.getOrNull() }
        entries.add(TodayAgendaEntry.ExamEntry(exam, start, end))
    }

    return entries.sortedBy(TodayAgendaEntry::startAt)
}
