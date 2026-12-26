package com.ltyksa.gltuschedule.campus

import com.ltyksa.gltuschedule.data.CoursePalette
import com.ltyksa.gltuschedule.import.WebTimetableParser
import com.ltyksa.gltuschedule.model.Course
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import org.json.JSONObject
import org.jsoup.Jsoup

data class PortalResult(
    val term: String,
    val week: Int?,
    val courses: List<Course> = emptyList(),
    val exams: List<Exam> = emptyList(),
    val grades: List<Grade> = emptyList(),
    val targets: List<CreditTarget> = emptyList(),
)

private typealias Row = Map<String, String>

private fun Row.cell(vararg names: String) =
    names.firstNotNullOfOrNull { get(it)?.takeUnless { v -> v.isBlank() || v == "null" } }.orEmpty()

object PortalParser {
    private val known =
        listOf(
            "课程名称",
            "课程代码",
            "课程号",
            "成绩",
            "学分",
            "绩点",
            "考试时间",
            "考试日期",
            "考场",
            "考试地点",
            "座位号",
            "学年",
            "学期",
            "学年学期",
            "星期",
            "节次",
            "课表信息",
            "项目",
            "学分要求",
            "要求学分",
            "已修学分",
            "应修学分",
            "获得学分",
            "毕业要求",
            "课程性质",
            "考试性质",
            "课程类别",
            "毕业学分要求",
            "公选课学分要求",
            "课程归属",
            "课程模块",
            "学分类型",
            "已获学分",
            "最低学分",
            "学分要求值",
            "模块名称",
            "计划学分",
            "毕业学分",
            "类别",
        )

    private fun clean(s: String) = s.filterNot { it.isWhitespace() || it == '\u00a0' }

    private fun tables(html: String): List<List<Row>> {
        val doc = Jsoup.parse(html)
        val headers = doc.select("thead tr").map { h -> h.children().map { clean(it.text()) } }
        return doc.select("table").mapNotNull { table ->
            val rows = table.select("tr").filter { it.closest("table") == table }
            val head =
                rows.firstOrNull { tr -> tr.children().count { clean(it.text()) in known } >= 2 }
            val data =
                rows.filter {
                    it != head && !it.hasClass("jqgfirstrow") && it.select("td").isNotEmpty()
                }
            val size = data.maxOfOrNull { it.childrenSize() } ?: return@mapNotNull null
            val columns =
                head?.children()?.map { clean(it.text()) }
                    ?: headers.singleOrNull { it.size == size }
                    ?: emptyList()
            data.map { tr ->
                buildMap {
                    tr.children().forEachIndexed { i, td ->
                        val value = td.text().trim()
                        columns.getOrNull(i)?.let { put(it, value) }
                        if (td.hasAttr("aria-describedby"))
                            put(td.attr("aria-describedby").substringAfterLast('_'), value)
                    }
                }
            }
        }
    }

    // 仅从固定词表构建导出内容。网页原文、原始值、异常消息、URL 均不进入摘要。
    fun diagnostic(html: String, service: Service, total: Int): String {
        val groups = tables(html)
        val fields = groups.flatten().flatMap { it.keys }.toSet()
        val labels = known.filter { it in fields }
        val parsed = runCatching { parse(service, "", html, "", total) }.getOrNull()
        val n =
            parsed?.let { it.exams.size + it.grades.size + it.targets.size + it.courses.size } ?: 0
        val rows = groups.maxOfOrNull { it.size } ?: 0
        val state =
            when {
                total > rows -> "分页未完整加载，请显示全部记录"
                n > 0 -> "识别成功，共 $n 条"
                rows == 0 -> "没有可读取的表格，请检查登录和加载状态"
                else -> "缺少必要列或记录格式与所选服务不匹配"
            }
        return listOf(
                "正方教务 · ${service.title}",
                "表格 ${groups.size} · 最大行数 $rows · 总条数 ${total.takeIf { it > 0 } ?: "未知"}",
                "已知列 ${labels.joinToString("、").ifEmpty { "无" }}",
                "其他列 ${fields.size - labels.size}",
                state,
            )
            .joinToString("\n")
    }

    fun parse(
        service: Service,
        owner: String,
        html: String,
        selectedTerm: String,
        total: Int = 0,
        json: String = "",
    ): PortalResult {
        val term = selectedTerm.ifBlank { WebTimetableParser.guessSemester(html).orEmpty() }
        val base = PortalResult(term, WebTimetableParser.guessCurrentWeek(html))
        fun jsonRows(): List<Row> {
            val response = JSONObject(json)
            val items = response.optJSONArray("kbList") ?: response.getJSONArray("items")
            val expected = response.optInt("totalResult")
            require(expected <= 0 || items.length() >= expected) { "分页数据未完整加载" }
            return List(items.length()) { index ->
                val obj = items.getJSONObject(index)
                obj.keys().asSequence().associateWith { obj.optString(it).trim() }
            }
        }

        fun htmlRows(): List<Row> = tables(html).flatten()

        fun complete(count: Int, fromJson: Boolean, sourceSize: Int) {
            require(count > 0 && count >= total) { "结果为空或分页未加载完整" }
            if (fromJson) require(count == sourceSize) { "部分记录未能解析" }
        }
        return when (service) {
            Service.UPDATE -> {
                val domCourses = WebTimetableParser.parse(html).courses
                val courses = if (domCourses.isNotEmpty()) {
                    domCourses
                } else {
                    require(json.isNotBlank()) { "课表页面没有可识别的课程" }
                    val rows = jsonRows()
                    rows.map(::course).also { parsed ->
                        complete(parsed.size, true, rows.size)
                    }
                }
                if (domCourses.isNotEmpty()) complete(courses.size, false, courses.size)
                base.copy(courses = courses)
            }
            Service.GRADES -> {
                val rows = if (json.isNotBlank()) jsonRows() else htmlRows()
                val grades =
                    rows
                        .mapNotNull { r ->
                            val subject =
                                r.cell("课程名称", "课程名", "kcmc").ifBlank {
                                    return@mapNotNull null
                                }
                            val score =
                                r.cell("成绩", "总评成绩", "考试成绩", "cj").ifBlank {
                                    return@mapNotNull null
                                }
                            val year = r.cell("学年", "xnmmc", "xnm")
                            val semester =
                                r.cell("学期", "xqmmc").ifBlank {
                                    when (r.cell("xqm")) {
                                        "3" -> "1"
                                        "12" -> "2"
                                        else -> ""
                                    }
                                }
                            val label =
                                r.cell("学年学期")
                                    .ifBlank {
                                        if (year.isNotEmpty() && semester.isNotEmpty())
                                            "$year 第${semester}学期"
                                        else term
                                    }
                                    .ifBlank { "未标明学期" }
                            Grade(
                                owner,
                                label,
                                r.cell("课程代码", "课程号", "kch", "kcbh").ifBlank { subject },
                                r.cell("考试性质", "ksxzmc", "考核方式"),
                                subject,
                                score,
                                r.cell("学分", "xf").toDoubleOrNull(),
                                r.cell("绩点", "jd"),
                                listOf(
                                        r.cell("课程性质", "kcxzmc"),
                                        r.cell("课程类别", "kclbmc"),
                                        r.cell("课程归属", "kcgs"),
                                    )
                                    .filter(String::isNotBlank)
                                    .distinct()
                                    .joinToString("|"),
                            )
                        }
                        .distinct()
                complete(grades.size, json.isNotBlank(), rows.size)
                require(grades.distinctBy { Triple(it.term, it.code, it.type) }.size == grades.size)
                base.copy(grades = grades)
            }
            Service.EXAMS -> {
                val rows = if (json.isNotBlank()) jsonRows() else htmlRows()
                val exams =
                    rows
                        .mapNotNull { r ->
                            val subject =
                                r.cell("课程名称", "考试科目", "科目", "kcmc").ifBlank {
                                    return@mapNotNull null
                                }
                            val time =
                                r.cell("考试日期", "ksrq") +
                                    " " +
                                    r.cell("考试时间", "kssj", "开始时间") +
                                    " " +
                                    r.cell("结束时间")
                            val date =
                                Regex("""(20\d\d)[年./-](\d{1,2})[月./-](\d{1,2})""")
                                    .find(time)
                                    ?.groupValues ?: return@mapNotNull null
                            val day = runCatching {
                                LocalDate.of(date[1].toInt(), date[2].toInt(), date[3].toInt())
                            }.getOrNull() ?: return@mapNotNull null
                            val times =
                                Regex("""(\d{1,2})[:：](\d{2})(?::\d{2})?""")
                                    .findAll(time)
                                    .map {
                                        LocalTime.of(
                                            it.groupValues[1].toInt(),
                                            it.groupValues[2].toInt(),
                                        )
                                    }
                                    .toList()
                            val startTime = times.firstOrNull() ?: return@mapNotNull null
                            val start = day.atTime(startTime)
                            val end = times.getOrNull(1)?.let { day.atTime(it) }
                            if (end != null && end <= start) return@mapNotNull null
                            val kind = r.cell("考试名称", "ksmc", "考试性质")
                            Exam(
                                owner,
                                "school:$term:$subject:$kind:$start",
                                subject,
                                start.toString(),
                                end?.toString().orEmpty(),
                                r.cell("考场", "考试地点", "考场名称", "考试教室", "cdmc", "kch"),
                                r.cell("座位号", "座位", "zwh"),
                                term = term,
                            )
                        }
                        .distinct()
                complete(exams.size, json.isNotBlank(), rows.size)
                require(exams.distinctBy { it.key }.size == exams.size)
                base.copy(exams = exams)
            }
            Service.CREDITS -> {
                val rows = if (json.isNotBlank()) jsonRows() else htmlRows()
                val targets =
                    rows
                        .mapNotNull { r ->
                            val group = listOf("毕业学分要求", "公选课学分要求").firstOrNull { it in r }
                            val label =
                                if (group != null)
                                    r.cell(group)
                                        .takeIf(String::isNotBlank)
                                        ?.let { "$group · $it" }
                                        .orEmpty()
                                else
                                    r.cell(
                                        "项目",
                                        "课程类别",
                                        "课程性质",
                                        "学分类型",
                                        "课程模块",
                                        "毕业要求",
                                        "类别",
                                        "模块名称",
                                    )
                            val need =
                                (if (group != null) r.cell("学分")
                                    else r.cell("要求学分", "应修学分", "最低学分", "学分要求", "计划学分", "毕业学分"))
                                    .removeSuffix("学分")
                                    .toDoubleOrNull()
                            if (label.isBlank() || need == null || need <= 0) return@mapNotNull null
                            CreditTarget(
                                owner,
                                label,
                                need,
                                r.cell("已修学分", "获得学分", "已获学分", "实修学分").toDoubleOrNull(),
                            )
                        }
                        .distinct()
                complete(targets.size, json.isNotBlank(), rows.size)
                base.copy(targets = targets)
            }
        }
    }

    private fun course(row: Row): Course {
        val name = row.cell("kcmc")
        val slots = Regex("""\d+""").findAll(row.cell("jcs")).map { it.value.toInt() }.toList()
        val text = row.cell("zcd")
        val weeks = WebTimetableParser.parseWeekSet(text)
        require(
            name.isNotEmpty() &&
                slots.isNotEmpty() &&
                slots.first() in 1..13 &&
                slots.last() in slots.first()..13 &&
                weeks.isNotEmpty() &&
                text.split(',', '，').all { WebTimetableParser.parseWeekSet(it).isNotEmpty() }
        )
        return Course(
            name = name,
            teacher = row.cell("xm", "jsxm"),
            location = row.cell("cdmc"),
            dayOfWeek = DayOfWeek.of(row.cell("xqj").toInt()),
            startIndex = slots.first(),
            endIndex = slots.last(),
            startWeek = weeks.first(),
            endWeek = weeks.last(),
            weeks = weeks,
            weeksText = text,
            category = CoursePalette.inferCategory(name),
            credit = row.cell("xf").toDoubleOrNull(),
            raw = "正方课表",
        )
    }
}
