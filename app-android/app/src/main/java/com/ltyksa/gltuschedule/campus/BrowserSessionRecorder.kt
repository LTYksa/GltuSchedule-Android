package com.ltyksa.gltuschedule.campus

import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebView
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import kotlin.coroutines.resume

/** Records a WebView session as an ordered JSON event log. */
class BrowserSessionRecorder(private val context: Context) {
    data class PollResult(
        val changed: Boolean,
        val url: String,
        val title: String,
    )

    private val lock = Any()
    private val events = ArrayList<JSONObject>()
    private var sequence = 0
    private var startedAt = ""
    private var sessionId = ""

    @Volatile var active: Boolean = false
        private set

    fun start(url: String = "") {
        synchronized(lock) {
            events.clear()
            sequence = 0
            startedAt = Instant.now().toString()
            sessionId = UUID.randomUUID().toString()
            active = true
            recordLocked("session_start", JSONObject().put("url", safeUrl(url)))
        }
    }

    fun stop() {
        synchronized(lock) {
            if (!active) return
            recordLocked("session_stop", JSONObject())
            active = false
        }
    }

    fun hasData(): Boolean = synchronized(lock) { events.isNotEmpty() }

    fun recordAppEvent(stage: String, details: JSONObject = JSONObject()) {
        record("app_diagnostic", JSONObject().put("stage", stage).put("details", sanitizeObject(details)))
    }

    fun recordNavigationStart(url: String) = record("navigation_start", JSONObject().put("url", safeUrl(url)))

    fun recordRequest(request: WebResourceRequest) {
        val headers = JSONObject()
        request.requestHeaders.forEach { (key, value) ->
            headers.put(key, if (key.contains("cookie", true) || key.contains("authorization", true)) "[masked]" else value)
        }
        record(
            "resource_request",
            JSONObject()
                .put("url", safeUrl(request.url.toString()))
                .put("method", request.method)
                .put("mainFrame", request.isForMainFrame)
                .put("headers", headers),
        )
    }

    fun recordError(url: String, description: String, code: Int) =
        record(
            "page_error",
            JSONObject().put("url", safeUrl(url)).put("description", sanitizeText(description)).put("code", code),
        )

    fun recordConsole(message: String, source: String, line: Int, level: String) =
        record(
            "console",
            JSONObject()
                .put("message", sanitizeConsoleMessage(message, level))
                .put("source", safeUrl(source))
                .put("line", line)
                .put("level", level),
        )

    private fun record(type: String, data: JSONObject) {
        synchronized(lock) {
            if (active) recordLocked(type, data)
        }
    }

    private fun recordLocked(type: String, data: JSONObject) {
        events +=
            JSONObject()
                .put("sequence", sequence++)
                .put("at", Instant.now().toString())
                .put("type", type)
                .put("data", data)
    }

    private suspend fun WebView.evaluate(script: String): String =
        suspendCancellableCoroutine { continuation ->
            evaluateJavascript(script) { value ->
                if (continuation.isActive) continuation.resume(value ?: "null")
            }
        }

    suspend fun install(view: WebView) {
        val script = context.assets.open("browser_recorder.js").bufferedReader().use { it.readText() }
        view.evaluate(script)
    }

    suspend fun capture(view: WebView, reason: String) {
        if (!active) return
        install(view)
        val raw = view.evaluate("window.__gltuBrowserRecorder.snapshot(${JSONObject.quote(reason)})")
        if (raw == "null" || raw.isBlank()) return
        runCatching { JSONObject(raw) }.onSuccess { snapshot ->
            record("page_snapshot", sanitizeSnapshot(snapshot))
        }
    }

    suspend fun poll(view: WebView): PollResult {
        if (!active) return PollResult(false, "", "")
        install(view)
        val raw = view.evaluate("window.__gltuBrowserRecorder.poll()")
        if (raw == "null" || raw.isBlank()) return PollResult(false, "", "")
        val state = runCatching { JSONObject(raw) }.getOrNull() ?: return PollResult(false, "", "")
        val clicks = state.optJSONArray("clicks") ?: JSONArray()
        for (index in 0 until clicks.length()) {
            record("click", sanitizeClick(clicks.optJSONObject(index) ?: JSONObject()))
        }
        val changed = clicks.length() > 0 || state.optBoolean("changed")
        return PollResult(changed, state.optString("url"), state.optString("title"))
    }

    fun toJson(): String =
        synchronized(lock) {
            JSONObject()
                .put("format", "gltu.debug-session.v2")
                .put("sessionId", sessionId)
                .put("startedAt", startedAt)
                .put("active", active)
                .put("events", JSONArray(events))
                .toString(2)
        }

    private fun sanitizeSnapshot(raw: JSONObject): JSONObject {
        val page = raw.optJSONObject("page") ?: JSONObject()
        val safeTables = JSONArray()
        val snippets = JSONArray()
        val tables = raw.optJSONArray("tables") ?: JSONArray()
        for (index in 0 until tables.length()) {
            val table = tables.optJSONObject(index) ?: continue
            val html = table.optString("html")
            val classes = table.optString("class")
            val id = table.optString("id")
            val rows = table.optJSONArray("rows")
            val columns = table.optJSONArray("columns") ?: JSONArray()
            safeTables.put(
                JSONObject()
                    .put("index", table.optInt("index", index))
                    .put("id", sanitizeText(id).take(80))
                    .put("class", sanitizeText(classes).take(160))
                    .put("framePath", table.optString("framePath").take(40))
                    .put("rowCount", table.optInt("rowCount", rows?.length() ?: 0))
                    .put("columns", sanitizedColumns(columns)),
            )
            if (snippets.length() < MAX_SNIPPETS && isTimetableTable(id, classes, html)) {
                val sanitized = sanitizeTable(html)
                if (sanitized.isNotBlank()) {
                    snippets.put(
                        JSONObject()
                            .put("index", table.optInt("index", index))
                            .put("framePath", table.optString("framePath").take(40))
                            .put("html", sanitized),
                    )
                }
            }
        }
        return JSONObject()
            .put("reason", raw.optString("reason"))
            .put("capturedAt", raw.optString("capturedAt"))
            .put(
                "page",
                JSONObject()
                    .put("url", safeUrl(page.optString("url")))
                    .put("title", sanitizeText(page.optString("title")))
                    .put("readyState", page.optString("readyState"))
                    .put("characterSet", page.optString("characterSet")),
            )
            .put("visibleTextLength", raw.optInt("visibleTextLength", raw.optString("visibleText").length))
            .put("tableCount", tables.length())
            .put("tables", safeTables)
            .put("timetableSnippets", snippets)
            .put("forms", sanitizeForms(raw.optJSONArray("forms") ?: JSONArray()))
            .put("resources", sanitizeResources(raw.optJSONArray("resources") ?: JSONArray()))
    }

    private fun sanitizeClick(raw: JSONObject): JSONObject {
        val target = raw.optJSONObject("target") ?: JSONObject()
        val attributes = JSONObject()
        val rawAttributes = target.optJSONObject("attributes") ?: JSONObject()
        rawAttributes.keys().forEach { key ->
            if (key in setOf("class", "role", "type", "href", "id", "name", "aria-label", "data-toggle")) {
                attributes.put(key, if (key == "href") safeUrl(rawAttributes.optString(key)) else sanitizeText(rawAttributes.optString(key)))
            }
        }
        return JSONObject()
            .put("at", raw.optString("at"))
            .put("url", safeUrl(raw.optString("url")))
            .put("x", raw.optInt("x"))
            .put("y", raw.optInt("y"))
            .put(
                "target",
                JSONObject()
                    .put("tag", target.optString("tag"))
                    .put("id", target.optString("id").take(80))
                    .put("classes", target.optString("classes").take(160))
                    .put("text", sanitizeClickText(target.optString("text")))
                    .put("attributes", attributes),
            )
    }

    private fun sanitizeForms(forms: JSONArray): JSONArray = JSONArray().also { safe ->
        for (index in 0 until forms.length()) {
            val form = forms.optJSONObject(index) ?: continue
            val fields = JSONArray()
            val sourceFields = form.optJSONArray("fields") ?: JSONArray()
            for (fieldIndex in 0 until sourceFields.length()) {
                val field = sourceFields.optJSONObject(fieldIndex) ?: continue
                val name = field.optString("name")
                val value = if (name in setOf("xnm", "xqm")) field.optString("value") else "[masked]"
                fields.put(
                    JSONObject()
                        .put("name", name.take(80))
                        .put("id", field.optString("id").take(80))
                        .put("type", field.optString("type"))
                        .put("value", value),
                )
            }
            safe.put(
                JSONObject()
                    .put("index", form.optInt("index", index))
                    .put("action", safeUrl(form.optString("action")))
                    .put("method", form.optString("method"))
                    .put("fields", fields),
            )
        }
    }

    private fun sanitizeResources(resources: JSONArray): JSONArray = JSONArray().also { safe ->
        for (index in 0 until resources.length()) {
            val resource = resources.optJSONObject(index) ?: continue
            safe.put(
                JSONObject()
                    .put("name", safeUrl(resource.optString("name")))
                    .put("type", resource.optString("type"))
                    .put("duration", resource.optInt("duration")),
            )
        }
    }

    private fun sanitizedColumns(values: JSONArray) = JSONArray().also { safe ->
        for (index in 0 until values.length()) {
            val value = sanitizeText(values.optString(index)).trim().take(80)
            val isStructure =
                value.matches(Regex("星期[一二三四五六日天]")) ||
                    value in setOf("时间段", "节次", "课表信息", "课程名称", "课程名", "周数", "校区", "上课地点", "教师", "学年", "学期")
            safe.put(if (isStructure) value else "[脱敏列]")
        }
    }

    private fun sanitizeClickText(raw: String): String {
        val text = sanitizeText(raw).trim()
        val safeLabels = setOf("查询", "个人课表查询", "返回", "确定", "取消", "关闭", "登录", "退出", "上一页", "下一页")
        return if (text in safeLabels) {
            text
        } else if (text.isBlank()) {
            ""
        } else {
            "[脱敏交互文字]"
        }
    }

    private fun sanitizeConsoleMessage(message: String, level: String): String {
        if (level !in setOf("ERROR", "WARNING")) return "[网页控制台日志已脱敏]"
        return sanitizeText(message)
            .replace(Regex("(['\"]).*?\\1"), "'[脱敏文本]'")
            .take(300)
    }

    private fun sanitizeObject(source: JSONObject): JSONObject = JSONObject().also { safe ->
        source.keys().forEach { key ->
            val value = source.opt(key)
            safe.put(
                key,
                when (value) {
                    is JSONObject -> sanitizeObject(value)
                    is JSONArray -> JSONArray().also { array ->
                        for (index in 0 until value.length()) {
                            val item = value.opt(index)
                            array.put(if (item is String) sanitizeText(item).take(200) else item)
                        }
                    }
                    is String -> when {
                        key == "stage" || key == "exceptionType" || key == "diagnosticCode" ||
                            key == "snapshotError" || key == "snapshotWarning" ->
                            value.takeIf { DIAGNOSTIC_TOKEN.matches(it) } ?: "unknown"
                        key == "reason" -> value.takeIf { it in SAFE_DIAGNOSTIC_REASONS } ?: "unknown"
                        key == "source" -> value.takeIf { it in setOf("portal_menu", "bookmark") } ?: "unknown"
                        key.contains("url", ignoreCase = true) -> safeUrl(value)
                        else -> sanitizeText(value).take(200)
                    }
                    else -> value
                },
            )
        }
    }

    private fun isTimetableTable(id: String, classes: String, html: String) =
        id.contains("kbgrid", ignoreCase = true) ||
            classes.contains("timetable", ignoreCase = true) ||
            (html.contains("星期") && html.contains("节次") && html.contains("周"))

    private fun sanitizeTable(html: String): String {
        if (html.isBlank()) return ""
        val table = Jsoup.parseBodyFragment(html).selectFirst("table") ?: return ""
        table.select("script,style,input,textarea,button,iframe,frame,img,svg").remove()
        (listOf(table) + table.select("*")).forEach { element ->
            val allowed = setOf("class", "id", "rowspan", "colspan", "role")
            element.attributes().asList().map { it.key }.filterNot(allowed::contains).forEach { element.removeAttr(it) }
            if (element.hasAttr("id")) element.attr("id", sanitizeText(element.id()).take(80))
        }
        table.select("tr").drop(MAX_SNIPPET_ROWS).forEach { it.remove() }
        table.select("th,td").forEach { cell ->
            cell.textNodes().forEach { node -> node.text(sanitizedCellText(node.text())) }
            cell.select("*").forEach { child ->
                child.textNodes().forEach { node -> node.text(sanitizedCellText(node.text())) }
            }
        }
        while (table.outerHtml().length > MAX_SNIPPET_CHARS && table.select("tr").size > 1) {
            table.select("tr").last()?.remove()
        }
        return table.outerHtml()
    }

    private fun sanitizedCellText(raw: String): String {
        val value = raw.trim()
        if (value.isEmpty()) return value
        if (value.matches(Regex("星期[一二三四五六日天]"))) return value
        if (value.matches(Regex("第?\\s*\\d{1,2}\\s*[-~—－至]?\\s*\\d{0,2}\\s*节"))) return value
        if (value.matches(Regex("\\d{1,2}\\s*[-~—－至]?\\s*\\d{0,2}\\s*[（(]?[单双]?[）)]?\\s*周"))) return value
        val labels = Regex("(周数|星期|节次|上课时间|课程名称|课程名|课程性质|校区|上课地点|教室|教师|任课教师|教学班|学分)\\s*[：:]?")
        val label = labels.find(value)?.value
        if (label != null && value.length <= 80) return "$label [脱敏]"
        if (value in setOf("时间段", "星期", "节次", "课表信息", "学年", "学期")) return value
        return "[课程信息]"
    }

    private fun sanitizeText(raw: String): String =
        raw
            .replace(Regex("学号\\s*[：:]?\\s*[A-Za-z0-9_-]{5,32}"), "学号 [masked]")
            .replace(Regex("(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{8,}(?![A-Za-z0-9_-])"), "[masked]")
            .replace(Regex("([^\\s<>，,。]{1,20})的课表"), "[姓名]的课表")
            .replace(Regex("(?i)(token|ticket|session|password|passwd|secret|cookie|authorization)=?[^&\\s]*"), "$1=[masked]")

    private fun safeUrl(raw: String): String {
        if (raw.isBlank()) return ""
        val safe = sanitizeText(raw)
        return runCatching {
            val uri = android.net.Uri.parse(safe)
            val path = uri.path.orEmpty().replace(Regex("(/https/)[^/]+"), "\$1[masked]")
            val builder = uri.buildUpon().encodedPath(path).clearQuery()
            uri.queryParameterNames.forEach { name ->
                val value = if (name in setOf("gnmkdm", "layout")) uri.getQueryParameter(name).orEmpty() else "[masked]"
                builder.appendQueryParameter(name, value)
            }
            builder.build().toString()
        }.getOrDefault("[masked-url]")
    }

    private companion object {
        val DIAGNOSTIC_TOKEN = Regex("[A-Za-z][A-Za-z0-9_]{0,79}")
        val SAFE_DIAGNOSTIC_REASONS = setOf(
            "结果为空或分页未加载完整",
            "分页数据未完整加载",
            "部分记录未能解析",
            "课表页面没有可识别的课程",
            "无法核实账号，请手动刷新",
            "登录已失效，请在学校网页重新登录",
            "学校账号已变更，请从校园生活重新关联账号",
            "网页已跳转，请在结果页重试",
            "学号与当前账号不一致，请切换学校账号",
            "课表接口数据未读取完整，且页面内容无法解析。请重新查询课表。",
        )
        const val MAX_SNIPPETS = 2
        const val MAX_SNIPPET_CHARS = 12000
        const val MAX_SNIPPET_ROWS = 24
    }
}
