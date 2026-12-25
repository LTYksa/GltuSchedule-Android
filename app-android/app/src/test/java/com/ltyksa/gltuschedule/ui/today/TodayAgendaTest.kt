package com.ltyksa.gltuschedule.ui.today

import com.ltyksa.gltuschedule.campus.Exam
import com.ltyksa.gltuschedule.data.DaySection
import com.ltyksa.gltuschedule.data.TimeSlot
import com.ltyksa.gltuschedule.model.Course
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class TodayAgendaTest {

    @Test
    fun `combines today's courses and exams in start-time order`() {
        val today = LocalDate.of(2026, 10, 5)
        val agenda = buildTodayAgenda(
            courses = listOf(course("上午课程", DayOfWeek.MONDAY, 1, 2)),
            exams = listOf(
                exam("later", "2026-10-05T14:00"),
                exam("earlier", "2026-10-05T08:10"),
                exam("tomorrow", "2026-10-06T08:30"),
            ),
            slots = slots(),
            today = today,
            firstWeekMonday = today,
            effectiveDate = today,
            coursesBlocked = false,
        )

        assertEquals(
            listOf("earlier", "上午课程", "later"),
            agenda.map {
                when (it) {
                    is TodayAgendaEntry.CourseEntry -> it.course.name
                    is TodayAgendaEntry.ExamEntry -> it.exam.key
                }
            },
        )
    }

    @Test
    fun `makeup day uses source weekday and source week`() {
        val today = LocalDate.of(2026, 10, 11)
        val sourceDate = LocalDate.of(2026, 10, 7)
        val agenda = buildTodayAgenda(
            courses = listOf(
                course("本周三课程", DayOfWeek.WEDNESDAY, 2, 2),
                course("下周三课程", DayOfWeek.WEDNESDAY, 3, 3),
            ),
            exams = emptyList(),
            slots = slots(),
            today = today,
            firstWeekMonday = LocalDate.of(2026, 9, 28),
            effectiveDate = sourceDate,
            coursesBlocked = false,
        )

        assertEquals(listOf("本周三课程"), agenda.map { (it as TodayAgendaEntry.CourseEntry).course.name })
    }

    @Test
    fun `blocked course day still shows exams`() {
        val today = LocalDate.of(2026, 10, 5)
        val agenda = buildTodayAgenda(
            courses = listOf(course("课程", DayOfWeek.MONDAY, 1, 2)),
            exams = listOf(exam("考试", "2026-10-05T09:00")),
            slots = slots(),
            today = today,
            firstWeekMonday = today,
            effectiveDate = today,
            coursesBlocked = true,
        )

        assertEquals(1, agenda.size)
        assertEquals("考试", (agenda.single() as TodayAgendaEntry.ExamEntry).exam.key)
    }

    private fun course(name: String, day: DayOfWeek, startWeek: Int, endWeek: Int) = Course(
        id = name.hashCode().toLong(),
        name = name,
        teacher = "",
        location = "教室",
        dayOfWeek = day,
        startIndex = 1,
        endIndex = 2,
        startWeek = startWeek,
        endWeek = endWeek,
    )

    private fun exam(key: String, start: String) = Exam(
        owner = "local",
        key = key,
        subject = key,
        start = start,
        end = "",
        room = "考场",
        seat = "",
    )

    private fun slots() = listOf(
        TimeSlot(1, "第1节", "08:20", "08:50", DaySection.MORNING),
        TimeSlot(2, "第2节", "09:00", "09:40", DaySection.MORNING),
    )
}
