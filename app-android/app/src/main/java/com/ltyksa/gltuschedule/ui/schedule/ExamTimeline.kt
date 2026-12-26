package com.ltyksa.gltuschedule.ui.schedule

import com.ltyksa.gltuschedule.campus.Exam
import com.ltyksa.gltuschedule.data.TimeSlot
import com.ltyksa.gltuschedule.model.Course
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

private fun String.minuteOfDay() = LocalTime.parse(this).toSecondOfDay() / 60

internal data class ScheduledExam(val exam: Exam, val date: LocalDate, val start: Int, val end: Int?) {
    val startLabel = exam.start.substring(11, 16)
    val endLabel = end?.let { exam.end.substring(11, 16) }
    val timeLabel = if (endLabel == null) "$startLabel 开考" else "$startLabel–$endLabel"

    // 缺少结束时间时只判断开考这一刻，不把最小显示高度算作考试时长。
    fun overlaps(from: Int, until: Int) =
        start < until && (end?.let { it > from } ?: (start >= from))

    fun conflicts(course: Course, slots: List<TimeSlot>): Boolean {
        val first = slots.firstOrNull { it.index == course.startIndex } ?: return false
        val last = slots.firstOrNull { it.index == course.endIndex } ?: slots.last()
        return overlaps(first.startTime.minuteOfDay(), last.endTime.minuteOfDay())
    }
}

internal fun scheduleExams(exams: List<Exam>): Map<LocalDate, List<ScheduledExam>> =
    exams.filterNot { it.hidden }.mapNotNull { exam ->
        val start = runCatching { LocalDateTime.parse(exam.start) }.getOrNull() ?: return@mapNotNull null
        val end = exam.end.takeIf { it.isNotBlank() }?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        ScheduledExam(
            exam, start.toLocalDate(), start.toLocalTime().toSecondOfDay() / 60,
            end?.takeIf { it > start && it.toLocalDate() == start.toLocalDate() }
                ?.toLocalTime()?.toSecondOfDay()?.div(60),
        )
    }.sortedBy { it.start }.groupBy { it.date }

// 坐标单位为一节课的高度。保留原节次高度，仅为本周考试经过的空档分配空间。
internal class ExamTimeline(slots: List<TimeSlot>, exams: List<ScheduledExam>, private val minHeight: Float = 1f) {
    private data class Segment(val start: Int, val end: Int, val top: Float, val height: Float)
    private val segments = mutableListOf<Segment>()
    val rows = mutableListOf<Float>()
    var height = 0f
        private set

    init {
        fun append(start: Int, end: Int, size: Float) {
            segments += Segment(start, end, height, size)
            height += size
        }
        fun gap(start: Int, end: Int) {
            if (end > start && exams.any { it.overlaps(start, end) }) {
                append(start, end, (end - start) / 40f)
            }
        }
        val firstSlot = slots.firstOrNull()?.startTime?.minuteOfDay()
        var previous = listOfNotNull(firstSlot, exams.minOfOrNull { it.start }).minOrNull() ?: 0
        for (slot in slots) {
            val start = slot.startTime.minuteOfDay()
            gap(previous, start)
            // 例如 08:55 仅有开考时间，给卡片留足空间，避免遮住 09:00 的课。
            for (item in exams) {
                if (item.start < start && (item.end ?: item.start) <= start) {
                    height = maxOf(height, position(item.start) + minHeight)
                }
            }
            rows += height
            previous = slot.endTime.minuteOfDay()
            append(start, previous, 1f)
        }
        val last = exams.maxOfOrNull { it.end ?: it.start } ?: previous
        if (last > previous) append(previous, last, (last - previous) / 40f)
        val bottom = exams.maxOfOrNull { position(it.start) + minHeight } ?: 0f
        height = maxOf(height, bottom)
    }

    fun position(minute: Int): Float {
        val segment = segments.firstOrNull { minute < it.end }
            ?: return segments.lastOrNull()?.let { it.top + it.height } ?: 0f
        val fraction = (minute - segment.start).coerceAtLeast(0).toFloat() / (segment.end - segment.start)
        return segment.top + segment.height * fraction
    }

    fun size(item: ScheduledExam) = maxOf(minHeight, (item.end?.let(::position) ?: 0f) - position(item.start))
}

internal sealed interface DayItem {
    data class Lesson(val course: Course) : DayItem
    data class ExamEntry(val item: ScheduledExam) : DayItem
}

internal fun dayItems(courses: List<Course>, exams: List<ScheduledExam>, slots: List<TimeSlot>, blocked: Boolean): List<DayItem> {
    val lessons = if (blocked) emptyList() else courses.map { DayItem.Lesson(it) }
    val starts = slots.associate { it.index to it.startTime.minuteOfDay() }
    return (exams.map { DayItem.ExamEntry(it) } + lessons).sortedBy {
        when (it) {
            is DayItem.Lesson -> starts[it.course.startIndex] ?: Int.MAX_VALUE
            is DayItem.ExamEntry -> it.item.start
        }
    }
}
