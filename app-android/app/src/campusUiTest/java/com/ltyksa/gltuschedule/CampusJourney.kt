package com.ltyksa.gltuschedule

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.ltyksa.gltuschedule.campus.*
import com.ltyksa.gltuschedule.database.AppDatabase
import com.ltyksa.gltuschedule.database.mapper.*
import com.ltyksa.gltuschedule.model.Course
import java.time.DayOfWeek
import kotlinx.coroutines.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w411dp-h900dp")
class CampusJourney {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Before
    fun setup() {
        androidx.test.espresso.IdlingPolicies.setMasterPolicyTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
    }

    @Test
    fun realRoomMerge() {
        val model = ViewModelProvider(ui.activity)[CampusModel::class.java]
        val db = AppDatabase.getInstance(ui.activity)
        val course =
            Course(
                name = "英语",
                teacher = "周",
                location = "A101",
                dayOfWeek = DayOfWeek.MONDAY,
                startIndex = 1,
                endIndex = 2,
                startWeek = 1,
                endWeek = 16,
            )
        val result = PortalResult("2026-2027 第1学期", 1, courses = listOf(course))
        val dao = db.courseDao()
        fun data() = runBlocking(Dispatchers.IO) { dao.getAllSync().map { it.toDomain() } }
        runBlocking {
            dao.upsert(course.copy(name = "选修").toEntity())
            model.receive(result, Service.UPDATE, "", false)
        }
        ui.onNodeWithText("取消").performClick()
        Assert.assertEquals(1, data().size)
        runBlocking { model.receive(result, Service.UPDATE, "", false) }
        ui.onNodeWithText("确认合并").performClick()
        ui.waitUntil(5000) { !model.busy }
        val school = data().single { it.name == "英语" }
        runBlocking {
            model.receive(result, Service.UPDATE, "", true)
            dao.upsert(school.copy(location = "B203").toEntity())
            model.receive(
                result.copy(courses = listOf(course.copy(location = "C305"))),
                Service.UPDATE,
                "",
                true,
            )
        }
        ui.onNodeWithText("采用教务版本").assertExists()
        ui.onNodeWithText("确认合并").performClick()
        ui.waitUntil(5000) { !model.busy }
        Assert.assertEquals(2, data().size)
        Assert.assertEquals("B203", data().single { it.name == "英语" }.location)
    }

    @Test
    fun journey() {
        ui.onNodeWithContentDescription("校园生活").performClick()
        listOf("考试安排", "成绩查询", "学分查询", "课表更新").forEach { s ->
            ui.onNodeWithText(s).assertIsDisplayed()
        }
        ui.onNodeWithText("考试安排").performClick()
        ui.onNodeWithText("＋ 添加考试").performClick()
        ui.onNodeWithText("科目").performTextInput("英语")
        ui.onNodeWithText("保存").performClick()
        ui.waitUntil(6000) {
            ui.onAllNodesWithText("英语", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("成绩查询").performClick()
        ui.onNodeWithText("暂无成绩").assertIsDisplayed()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("学分查询").performClick()
        ui.onNodeWithText("尚未同步成绩").assertIsDisplayed()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithText("课表更新").performClick()
        ui.onNodeWithText("每 6 小时").performClick()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithContentDescription("校园生活").assertIsDisplayed()
    }

    @Test
    fun pullBothViews() {
        for (mode in listOf("周", "日")) {
            ui.onAllNodesWithText(mode)[0].performClick()
            ui.waitForIdle()
            ui.onRoot().performTouchInput {
                swipe(Offset(center.x, height * 0.32f), Offset(center.x, height * 0.79f), 700L)
            }
            ui.onNodeWithText("考试安排").assertIsDisplayed()
            ui.onNodeWithContentDescription("返回").performClick()
        }
    }
}
