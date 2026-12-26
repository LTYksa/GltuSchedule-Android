package com.ltyksa.gltuschedule

import com.ltyksa.gltuschedule.ui.theme.AppThemeState
import com.ltyksa.gltuschedule.data.SchedulePreferences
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
        val db = AppDatabase.getInstance(ui.activity)
        runBlocking(Dispatchers.IO) {
            db.courseDao().clearAll()
            db.openHelper.writableDatabase.execSQL("DELETE FROM campus_exams")
        }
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
        ui.waitUntil(10000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            !model.busy
        }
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
        ui.waitUntil(10000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            !model.busy
        }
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
    fun sharedScheduleSettings() {
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("课表外观").performClick()
        ui.onNodeWithText("课表显示节数").performClick()
        ui.onAllNodesWithText("前 8 节").onLast().performClick()
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithContentDescription("课表").performClick()
        ui.onNodeWithContentDescription("课表设置").performClick()
        ui.onNodeWithText("前 8 节").assertIsDisplayed()
        ui.onNodeWithContentDescription("设置").assertDoesNotExist()
        capture("settings-drawer")
        ui.onNodeWithText("课表显示节数").performClick()
        ui.onNodeWithText("前 10 节").performClick()
        ui.onNodeWithContentDescription("关闭侧边栏").performClick()
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("课表外观").performClick()
        ui.onNodeWithText("前 10 节").assertIsDisplayed()
    }

    @Test
    fun settingsAndBrowser() {
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("教务系统导入").assertDoesNotExist()
        capture("settings-home")
        val previousTheme = AppThemeState.mode
        try {
            ui.runOnIdle { AppThemeState.mode = SchedulePreferences.THEME_DARK }
            capture("settings-dark")
        } finally {
            ui.runOnIdle { AppThemeState.mode = previousTheme }
        }
        listOf(
            "学期与周次" to "开学日期",
            "课表外观" to "主题与壁纸",
            "假期与调休" to "调休补课",
            "课程提醒" to "提醒内容",
            "日历同步" to "同步到手机日历",
            "关于" to "作者：",
        ).forEach { (page, option) ->
            ui.onNodeWithText(page).performScrollTo().performClick()
            ui.onNodeWithText(option).assertExists()
            if (page == "课程提醒") capture("reminders")
            ui.onNodeWithContentDescription("返回").performClick()
        }
        ui.onNodeWithText("课程管理").performScrollTo().performClick()
        ui.onNodeWithText("教务系统导入").performClick()
        ui.onNodeWithText("v.gltu.edu.cn").assertIsDisplayed()
        listOf("后退", "前进", "分享站点入口", "用浏览器打开站点入口", "刷新网页").forEach {
            ui.onNodeWithContentDescription(it).assertIsDisplayed()
        }
        ui.onNodeWithText("保存地址并解析").assertDoesNotExist()
        ui.onNodeWithText("预览课表").assertDoesNotExist()
        capture("browser")
        try {
            ui.runOnIdle { AppThemeState.mode = SchedulePreferences.THEME_DARK }
            capture("browser-dark")
        } finally {
            ui.runOnIdle { AppThemeState.mode = previousTheme }
        }
        ui.onNodeWithContentDescription("更多操作").performClick()
        ui.onNodeWithText("预览课表").assertExists()
        ui.onNodeWithText("保存地址并解析").assertExists()
        ui.onNodeWithText("换入口").performClick()
        ui.onNodeWithText("选择教务系统入口").assertExists()
        ui.onNodeWithContentDescription("关闭浏览器").performClick()
        ui.onNodeWithText("教务系统导入").assertIsDisplayed()
    }

    @Test
    fun schedulePreview() {
        val dao = AppDatabase.getInstance(ui.activity).courseDao()
        runBlocking(Dispatchers.IO) {
            listOf("高等数学", "大学英语", "程序设计", "线性代数", "信息技术", "音乐鉴赏", "体育").forEachIndexed { i, name ->
                val start = listOf(1, 3, 1, 5, 3, 5, 7)[i]
                dao.upsert(Course(name = name, teacher = "陈老师", location = "A${201 + i}",
                    dayOfWeek = DayOfWeek.of(i % 5 + 1), startIndex = start, endIndex = start + 1,
                    startWeek = 1, endWeek = 30).toEntity())
            }
        }
        ui.waitUntil(8000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            ui.onAllNodesWithText("高等数学").fetchSemanticsNodes().isNotEmpty()
        }
        capture("schedule")
        val previousTheme = AppThemeState.mode
        try {
            ui.runOnIdle { AppThemeState.mode = SchedulePreferences.THEME_DARK }
            capture("schedule-dark")
        } finally {
            ui.runOnIdle { AppThemeState.mode = previousTheme }
        }
        ui.onRoot().performTouchInput {
            swipe(Offset(center.x, center.y), Offset(center.x - 16f, center.y), 450L)
        }
        ui.onNode(hasText("第 1 周") and hasContentDescription("选择周次")).assertIsDisplayed()
        ui.onRoot().performTouchInput { swipeLeft() }
        ui.onNodeWithText("第 2 周").assertIsDisplayed()
        ui.onRoot().performTouchInput { swipeRight() }
        ui.onNode(hasText("第 1 周") and hasContentDescription("选择周次")).assertIsDisplayed()
        ui.onNodeWithContentDescription("校园生活").performClick()
        capture("campus")
        ui.onNodeWithContentDescription("返回").performClick()
        ui.onNodeWithContentDescription("设置").performClick()
        capture("settings")
        ui.onNodeWithText("课程管理").performClick()
        ui.onNodeWithText("教务系统导入").assertIsDisplayed()
        ui.onNodeWithText("课表分享码").performClick()
        capture("share")
        ui.onNodeWithText("粘贴分享码").performTextInput("sample")
        ui.onNodeWithText("导入并替换").performScrollTo().performClick()
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithText("粘贴分享码").assertExists()
    }

    private fun capture(name: String) {
        ui.waitForIdle()
        val root = ui.activity.window.decorView
        val bitmap = android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
        ui.runOnIdle { root.draw(android.graphics.Canvas(bitmap)) }
        java.io.File("build/$name.png").outputStream().use {
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test
    fun weekAndCourseJourney() {
        ui.onNodeWithContentDescription("选择周次").performClick()
        ui.onAllNodesWithText("第 1 周", substring = true).onLast().performClick()
        ui.onNodeWithContentDescription("下一周").performClick()
        ui.onNodeWithText("第 2 周").assertIsDisplayed()
        ui.onNodeWithContentDescription("上一周").performClick()
        ui.onNode(hasText("第 1 周") and hasContentDescription("选择周次")).assertIsDisplayed()
        ui.onNodeWithContentDescription("添加课程").performClick()
        ui.onNodeWithText("课程名称 *").performTextInput("高数")
        ui.onNodeWithText("保存课程").performScrollTo().performClick()
        ui.waitUntil(8000) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            ui.onAllNodesWithContentDescription("选择周次").fetchSemanticsNodes().isNotEmpty() &&
                ui.onAllNodesWithText("高数").fetchSemanticsNodes().isNotEmpty()
        }
        ui.onNodeWithText("高数").performClick()
        ui.onNodeWithText("关闭").performClick()
        ui.onNode(hasText("第 1 周") and hasContentDescription("选择周次")).assertIsDisplayed()
    }

    @Test
    fun pullBothViews() {
        for (mode in listOf("周课表", "日课表")) {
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
