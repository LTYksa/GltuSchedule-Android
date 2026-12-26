package com.ltyksa.gltuschedule.campus

import com.ltyksa.gltuschedule.model.Course
import java.time.DayOfWeek
import org.junit.Assert.*
import org.junit.Test

class CampusTest {
    @Test
    fun groupedCreditTargetsRequireMatchingEvidence() {
        val page =
            """<table><tr><td>公选课学分要求</td><td>学分</td></tr>
            <tr><td>自然科学类</td><td>4</td></tr><tr><td>体育类</td><td>2</td></tr></table>"""
        val targets = PortalParser.parse(Service.CREDITS, "u", page, "").targets
        val grade = Grade("u", "1", "A", "", "地质学", "80", 2.0, "", "自然科学类")
        assertEquals(2.0, targets.first().progress(listOf(grade))!!, 0.001)
        assertNull(targets.last().progress(listOf(grade)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectMalformedPartialGradeResponse() {
        PortalParser.parse(
            Service.GRADES,
            "u",
            "",
            "",
            json = """{"items":[{"kcmc":"英语","cj":"75"},{"kcmc":"课程"}]}""",
        )
    }

    @Test
    fun firstImportRecognizesOldWebRecord() {
        val original = original.copy(raw = "original")
        val plan = mergeTimetable("A", listOf(original), emptyList(), listOf(original.copy(id = 0)))
        assertTrue(plan.requiresReview)
        assertEquals("关联", plan.changes.single().kind)
    }

    private val original = Course(7, "英语", "张老师", "301", DayOfWeek.MONDAY, 1, 2, 1, 16)
    private val manual = original.copy(id = 8, name = "选修课")
    private val link = original.asLink(7, "A")

    private fun merge(current: Course, remote: Course) =
        mergeTimetable("A", listOf(current, manual), listOf(link), listOf(remote.copy(id = 0)))

    @Test
    fun firstSyncPreservesManual() {
        val plan = mergeTimetable("A", listOf(manual), emptyList(), listOf(original))
        assertTrue(plan.requiresReview)
        assertEquals(listOf(manual), plan.preserved)
        assertEquals("新增", plan.changes.single().kind)
    }

    @Test
    fun repeatingSyncIsIdempotent() {
        val plan = merge(original, original)
        assertFalse(plan.requiresReview)
        assertTrue(plan.changes.isEmpty())
        assertEquals(listOf(manual), plan.preserved)
    }

    @Test
    fun localChangesSurviveUnchangedRemote() {
        assertTrue(merge(original.copy(location = "302"), original).changes.isEmpty())
    }

    @Test
    fun concurrentChangeNeedsChoice() {
        val plan = merge(original.copy(location = "302"), original.copy(location = "405"))
        assertTrue(plan.requiresReview)
        assertEquals("302", plan.changes.single().local?.location)
        assertEquals("405", plan.changes.single().remote?.location)
    }

    @Test
    fun remoteTimeChangeKeepsIdentity() {
        val plan = merge(original, original.copy(dayOfWeek = DayOfWeek.FRIDAY))
        assertEquals(7L, plan.changes.single().local!!.id)
        assertFalse(plan.requiresReview)
    }

    @Test
    fun accountsCannotSilentlyReplaceEachOther() {
        val plan = mergeTimetable("B", listOf(original), listOf(link), listOf(original))
        assertTrue(plan.requiresReview)
        assertTrue(plan.changes.any { it.conflict && it.remote == null })
    }

    @Test
    fun manualDeleteIsNotSilentlyReverted() {
        val plan = mergeTimetable("A", emptyList(), listOf(link), listOf(original))
        assertTrue(plan.changes.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun noBlankReplacement() {
        mergeTimetable("A", listOf(original), listOf(link), emptyList())
    }

    private val html =
        """<table><tr><th>学年学期</th><th>课程名称</th><th>学分</th><th>成绩</th></tr>
        <tr><td>2025-1</td><td>统计学</td><td>3.5</td><td>87</td></tr></table>"""

    @Test
    fun debugRemovesPrivateFields() {
        val report =
            PortalParser.diagnostic(
                html.replace("</tr>", "<td>姓名王某 学号123456 password=secret</td></tr>"),
                Service.GRADES,
                2,
            )
        listOf("王某", "123456", "secret", "87", "统计学", "2025-1").forEach {
            assertFalse(report.contains(it))
        }
        assertTrue(report.contains("分页未完整"))
    }

    @Test
    fun gradesDoNotDoubleCountRetakes() {
        val g = PortalParser.parse(Service.GRADES, "u", html, "").grades.single()
        assertEquals("2025-1", g.term)
        assertEquals(
            3.5,
            listOf(g, g.copy(term = "2026-2"), g.copy(code = "E", score = "不及格")).earned(),
            0.001,
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun incompletePageIsRejected() {
        PortalParser.parse(Service.GRADES, "u", html, "", 2)
    }

    @Test
    fun zhengfangGrades() {
        val json =
            """{"totalResult":1,"items":[{"kcmc":"英语","xf":"2","cj":"通过","xnmmc":"2025-2026","xqm":"12"}]}"""
        val grades = PortalParser.parse(Service.GRADES, "u", "", "", json = json).grades
        assertEquals("2025-2026 第2学期", grades.single().term)
        assertEquals(2.0, grades.earned(), 0.001)
    }

    @Test
    fun zhengfangExams() {
        val json =
            """{"items":[{"kcmc":"英语","kssj":"2026年6月2日 9:00-11:00","zwh":"18","cdmc":"A101"}]}"""
        val e = PortalParser.parse(Service.EXAMS, "u", "", "1", json = json).exams.single()
        assertEquals("2026-06-02T09:00", e.start)
        assertEquals("2026-06-02T11:00", e.end)
        assertEquals("18", e.seat)
    }

    @Test
    fun zhengfangTimetable() {
        val json =
            """{"kbList":[{"kcmc":"英语","xm":"张","jcs":"1-2","xqj":"2","cdmc":"A101","zcd":"1-6周(单),8周"}]}"""
        val c = PortalParser.parse(Service.UPDATE, "u", "", "1", json = json).courses.single()
        assertEquals(listOf(1, 3, 5, 8), c.weeks)
        assertEquals(DayOfWeek.TUESDAY, c.dayOfWeek)
    }

    @Test
    fun timetableUsesRenderedDomBeforeJsonFallback() {
        val html =
            """
            <table>
              <tr><th>星期</th><th>节次</th><th>课表信息</th></tr>
              <tr><td>星期一</td><td>1-2</td><td>
                <div>网页课程</div>
                <div>周数：1-16周</div>
                <div>上课地点：A101</div>
              </td></tr>
            </table>
            """.trimIndent()
        val result = PortalParser.parse(
            Service.UPDATE,
            "u",
            html,
            "2026-2027 第1学期",
            json = "malformed json that must not be needed",
        )
        assertEquals("网页课程", result.courses.single().name)
    }

    @Test
    fun trainingPlan() {
        val page =
            """<table><tr><td>项目</td><td>要求学分</td><td>已修学分</td></tr>
            <tr><td>毕业学分要求</td><td>140</td><td>109.5</td></tr></table>"""
        val t = PortalParser.parse(Service.CREDITS, "u", page, "").targets.single()
        assertEquals(30.5, t.required - t.earned!!, 0.001)
    }
}
