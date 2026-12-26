package com.ltyksa.gltuschedule.ui.schedule

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.ltyksa.gltuschedule.campus.Exam
import com.ltyksa.gltuschedule.data.GltuTimeTable
import com.ltyksa.gltuschedule.model.Course
import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w320dp-h640dp")
class ExamScheduleUiTest {
    @get:Rule val ui = createComposeRule()
    private val monday = LocalDate.parse("2026-10-05")
    private val dates = List(7) { monday.plusDays(it.toLong()) }
    private val course = Course(1, "英语", "", "", DayOfWeek.MONDAY, 1, 2, 1, 16)
    private val exam = Exam("local", "1", "高等数学期末考试", "2026-10-05T09:00", "2026-10-05T11:00", "A101", "18")

    @Test fun weeklyExamOpensSeatAndConflictingCourse() {
        var clicked: Course? = null
        ui.setContent {
            MaterialTheme {
                var selected by remember { mutableStateOf<ExamSelection?>(null) }
                WeekGridView(
                    scheduleExams(listOf(exam)), { selected = it }, listOf(course), GltuTimeTable.slots,
                    dates.map { "" to it.dayOfWeek }, dates, monday, false, emptyMap(),
                    List(7) { false }, false, { _, _ -> }, Modifier.fillMaxSize(),
                )
                selected?.let {
                    ExamDetails(it, { selected = null }, { c -> clicked = c; selected = null }, {})
                }
            }
        }
        ui.onNodeWithText("考·课").assertIsDisplayed()
        ui.onNodeWithText("11:00", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("考·课").performClick()
        ui.onNodeWithText("座位号  18").assertIsDisplayed()
        ui.onNode(hasText("英语") and hasAnyAncestor(hasAnyDescendant(hasText("同时段课程")))).performClick()
        ui.runOnIdle { assertEquals(course, clicked) }
        ui.onNodeWithText("考·课").assertIsDisplayed()
    }

    @Test fun lunchMarkerOnBlockedDayShowsStartAndOpensDetails() {
        val lunch = exam.copy(start = "2026-10-05T12:30", end = "", room = "", seat = "")
        ui.setContent {
            MaterialTheme {
                var selected by remember { mutableStateOf<ExamSelection?>(null) }
                WeekGridView(
                    scheduleExams(listOf(lunch)), { selected = it }, emptyList(), GltuTimeTable.slots,
                    dates.map { "" to it.dayOfWeek }, dates, monday, false, emptyMap(),
                    List(7) { true }, false, { _, _ -> }, Modifier.fillMaxSize(),
                )
                selected?.let { ExamDetails(it, { selected = null }, {}, {}) }
            }
        }
        ui.onNodeWithText("开考", useUnmergedTree = true).assertIsDisplayed()
        ui.onNodeWithText("12:30").performClick()
        ui.onNodeWithText("2026-10-05   12:30 开考").assertIsDisplayed()
        ui.onNodeWithText("座位号", substring = true).assertDoesNotExist()
        ui.onNodeWithText("考场", substring = true).assertDoesNotExist()
    }

    @Test fun blockedDayShowsUnknownEndWithoutInventingRoom() {
        val item = scheduleExams(listOf(exam.copy(end = "", room = "", seat = ""))).getValue(monday)
        var clicked: ExamSelection? = null
        ui.setContent {
            MaterialTheme {
                DayListView(
                    item, GltuTimeTable.slots, { clicked = it }, "周一", listOf(course), 1,
                    "假期", true, false, null, false, { _, _ -> }, {}, Modifier.fillMaxSize(),
                )
            }
        }
        ui.onNodeWithText("09:00 开考").assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(ExamSelection(item.single(), emptyList()), clicked) }
        ui.onNodeWithText("英语").assertDoesNotExist()
    }
}
