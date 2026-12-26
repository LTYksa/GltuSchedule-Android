package com.ltyksa.gltuschedule.ui.schedule

import com.ltyksa.gltuschedule.campus.Exam
import com.ltyksa.gltuschedule.data.GltuTimeTable
import com.ltyksa.gltuschedule.model.Course
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ExamTimelineTest {
    private val slots = GltuTimeTable.slots
    private val date = LocalDate.parse("2026-10-05")
    private val lesson = Course(1, "英语", "", "", DayOfWeek.MONDAY, 1, 2, 1, 16)
    private fun exam(start: String, end: String = ""): ScheduledExam {
        val raw = Exam("local", start, "高数", "${date}T$start", if (end.isEmpty()) "" else "${date}T$end", "", "")
        return scheduleExams(listOf(raw)).getValue(date).single()
    }

    @Test fun compactWithoutExams() {
        val axis = ExamTimeline(slots, emptyList())
        assertEquals(slots.indices.map(Int::toFloat), axis.rows)
        assertEquals(13f, axis.height)
    }

    @Test fun midPeriodAndBreak() {
        val item = exam("08:35", "09:20")
        val axis = ExamTimeline(slots, listOf(item))
        assertEquals(.5f, axis.position(item.start))
        assertEquals(1.25f, axis.rows[1])
        assertEquals(1.25f, axis.size(item))
        assertEquals(13.25f, axis.height)
    }

    @Test fun onlyLunchExpands() {
        val item = exam("12:30", "13:30")
        val axis = ExamTimeline(slots, listOf(item))
        assertEquals(5.625f, axis.position(item.start))
        assertEquals(1.5f, axis.size(item))
        assertEquals(7.875f, axis.rows[5])
        assertEquals(15.875f, axis.height)
    }

    @Test fun outsideSchedule() {
        val early = exam("07:20", "08:00")
        val late = exam("22:10")
        val axis = ExamTimeline(slots, listOf(early, late))
        assertEquals(1.5f, axis.rows.first())
        assertEquals(15.5f, axis.position(late.start))
        assertEquals(16.5f, axis.height)
    }

    @Test fun halfOpenIntervalsAndUnknownDuration() {
        assertTrue(exam("09:00", "11:00").conflicts(lesson, slots))
        assertFalse(exam("07:00", "08:20").conflicts(lesson, slots))
        assertFalse(exam("09:40", "11:00").conflicts(lesson, slots))
        val item = exam("09:39")
        assertTrue(item.conflicts(lesson, slots))
        assertFalse(item.overlaps(580, 610))
        assertEquals("09:39 开考", item.timeLabel)
        assertEquals(1f, ExamTimeline(slots, listOf(item)).size(item))
    }

    @Test fun minimumCardDoesNotCoverNextLesson() {
        val item = exam("08:55")
        val axis = ExamTimeline(slots, listOf(item))
        assertEquals(1.125f, axis.position(item.start))
        assertTrue(axis.position(item.start) + axis.size(item) <= axis.rows[1])
        assertFalse(item.conflicts(lesson.copy(startIndex = 2), slots))
    }

    @Test fun realDatesOnlyAndNoHiddenExams() {
        val raw = exam("10:30").exam
        val map = scheduleExams(listOf(raw, raw.copy(hidden = true), raw.copy(start = "invalid")))
        assertEquals(listOf(raw), map.getValue(date).map { it.exam })
        assertNull(map[date.plusDays(1)])
    }

    @Test fun dayListUsesActualTimesEvenWhenCoursesAreBlocked() {
        val early = exam("07:00")
        val late = exam("10:00")
        val exams = listOf(early, late)
        val courses = listOf(lesson)
        assertEquals(listOf(DayItem.ExamEntry(early), DayItem.Lesson(lesson), DayItem.ExamEntry(late)),
            dayItems(courses, exams, slots, false))
        assertEquals(exams.map { DayItem.ExamEntry(it) }, dayItems(courses, exams, slots, true))
        assertEquals(exams.map { DayItem.ExamEntry(it) }, dayItems(emptyList(), exams, slots, false))
    }
}
