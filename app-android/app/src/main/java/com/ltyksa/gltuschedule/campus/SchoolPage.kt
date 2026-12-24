package com.ltyksa.gltuschedule.campus

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.*
import com.ltyksa.gltuschedule.import.WebTimetableParser
import kotlin.coroutines.resume
import kotlinx.coroutines.*
import org.json.JSONObject

internal fun schoolUrl(raw: String): Boolean {
    val u = Uri.parse(raw)
    val host = u.host?.lowercase() ?: return false
    return u.scheme in listOf("http", "https") &&
        u.userInfo == null &&
        (host == "gltu.edu.cn" ||
            host.endsWith(".gltu.edu.cn") ||
            host.matches(Regex("""jwcweb[1-6]\.gltu\.cn""")))
}

@SuppressLint("SetJavaScriptEnabled")
fun portalView(context: Context): WebView =
    WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.allowFileAccess = true
        settings.allowContentAccess = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.setSupportZoom(true)
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.setSupportMultipleWindows(true)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.loadWithOverviewMode = true
        settings.useWideViewPort = true
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        webViewClient = WebViewClient()
    }

private suspend fun WebView.evaluate(script: String) =
    suspendCancellableCoroutine<String> { cont ->
        evaluateJavascript(script) { if (cont.isActive) cont.resume(it ?: "null") }
    }

private suspend fun WebView.snapshot(service: Service?, debug: Boolean): JSONObject {
    val script =
        withContext(Dispatchers.IO) {
            context.assets.open("campus.js").bufferedReader().use { it.readText() }
        }
    val kind = service?.name ?: "LOGIN"
    val result = JSONObject(evaluate("$script('$kind',${debug || !schoolUrl(url.orEmpty())})"))
    val ticket = result.optString("ticket")
    if (ticket.matches(Regex("gltu_[0-9]+"))) {
        repeat(85) {
            delay(200)
            val value =
                evaluate(
                    "(function(){let v=window['$ticket']; if(v) delete window['$ticket'];return v;})()"
                )
            if (value != "null") {
                val data = JSONObject(value)
                data.keys().forEach { result.put(it, data.get(it)) }
                return result
            }
        }
        error("timeout")
    }
    return result
}

// 返回 false 表示仍需用户在内嵌浏览器中操作。
suspend fun CampusModel.readPage(
    view: WebView,
    service: Service?,
    inspect: Boolean = false,
    automatic: Boolean = false,
    suppliedId: String = "",
    recorder: BrowserSessionRecorder? = null,
    needId: () -> Unit = {},
): Boolean {
    if (busy) return false
    busy = true
    message = ""
    var stage = if (inspect) "inspect_page" else "capture_page"
    fun fail(reason: String): Boolean {
        recorder?.recordAppEvent(
            "read_failed",
            JSONObject().put("stage", stage).put("service", service?.name ?: "LOGIN"),
        )
        if (automatic) updateStatus(reason) else message = reason
        return false
    }
    try {
        val source = view.url.orEmpty()
        recorder?.recordAppEvent(
            "read_started",
            JSONObject().put("service", service?.name ?: "LOGIN").put("inspect", inspect),
        )
        val trusted = schoolUrl(source)
        if (!trusted && service != Service.UPDATE) return fail("请进入本校教务系统后再操作")
        val page = withTimeout(21000) { view.snapshot(service, inspect) }
        stage = "validate_page"
        val html = page.optString("html")
        val json = page.optString("json")
        val total = page.optInt("total")
        val selectedTerm = page.optString("term")
        recorder?.recordAppEvent(
            "page_captured",
            JSONObject()
                .put("service", service?.name ?: "LOGIN")
                .put("htmlCharacters", html.length)
                .put("jsonCharacters", json.length)
                .put("totalRows", total)
                .put("selectedTerm", selectedTerm)
                .put("readyState", page.optJSONObject("debug")?.optJSONObject("page")?.optString("readyState").orEmpty()),
        )
        if (view.url != source) return fail("网页已跳转，请在结果页重试")
        if (page.optBoolean("login")) {
            if (!inspect) expired()
            return fail("登录已失效，请在学校网页重新登录")
        }
        if (page.optBoolean("incomplete")) return fail("分页数据未读完整，已保留原有记录。请重新查询。")
        if (inspect && service != null) {
            diagnostics =
                withContext(Dispatchers.Default) {
                    val summary = PortalParser.diagnostic(html, service, total)
                    val tables = page.optJSONObject("debug")?.optJSONArray("tables")?.length() ?: 0
                    "正方教务网页调试摘要\n$summary\n读取字符数 ${html.length} · 页面表格数 $tables · 学期 ${selectedTerm.ifBlank { "未识别" }}"
                }
            recorder?.recordAppEvent(
                "inspect_completed",
                JSONObject().put("service", service.name).put("htmlCharacters", html.length).put("totalRows", total),
            )
            return false
        }
        val detected =
            page
                .optString("student")
                .trim()
                .takeIf { it.matches(Regex("[a-zA-Z0-9_-]{5,32}")) }
                .orEmpty()
        if (automatic && (!matches(detected) || page.optString("json").isEmpty()))
            return fail("无法核实账号或完整课表，请手动刷新")
        if (service == null) {
            val student = detected.ifBlank { suppliedId }
            if (student.isBlank()) {
                needId()
                return false
            }
            bind(student)
            return true
        }
        if (trusted && detected.isNotEmpty() && owner != "local" && !matches(detected)) {
            expired()
            return fail("学校账号已变更，请从校园生活重新关联账号")
        }
        val account = if (trusted) detected.ifBlank { suppliedId } else ""
        if (trusted && account.isBlank() && (service != Service.UPDATE || owner != "local")) {
            needId()
            return false
        }
        if (account.isNotEmpty() && bound && !matches(account)) return fail("学号与当前账号不一致，请切换学校账号")
        if (account.isNotEmpty() && !bound) bind(account)
        val profile = owner
        stage = "parse_page"
        recorder?.recordAppEvent(
            "parse_started",
            JSONObject()
                .put("service", service.name)
                .put("term", selectedTerm)
                .put("htmlCharacters", html.length)
                .put("jsonCharacters", json.length)
                .put("hasJsonResponse", json.isNotBlank()),
        )
        val parsedWithDiagnostics =
            withContext(Dispatchers.Default) {
                val timetable =
                    if (service == Service.UPDATE) WebTimetableParser.parse(html)
                    else null
                if (timetable != null) {
                    recorder?.recordAppEvent(
                        "html_parser_result",
                        JSONObject()
                            .put("strategy", timetable.strategy)
                            .put("courseCount", timetable.courses.size),
                    )
                }
                PortalParser.parse(
                        service,
                        profile,
                        html,
                        selectedTerm,
                        total,
                        json,
                    ) to timetable
            }
        val parsed = parsedWithDiagnostics.first
        val timetable = parsedWithDiagnostics.second
        recorder?.recordAppEvent(
            "parse_completed",
            JSONObject()
                .put("service", service.name)
                .put("term", parsed.term)
                .put("source", if (timetable?.courses?.isNotEmpty() == true) "html" else if (json.isNotBlank()) "json_or_table" else "html")
                .put("strategy", timetable?.strategy.orEmpty())
                .put("courseCount", parsed.courses.size)
                .put("examCount", parsed.exams.size)
                .put("gradeCount", parsed.grades.size)
                .put("targetCount", parsed.targets.size),
        )
        if (owner != profile) return fail("账号已切换，请重试")
        val bookmark =
            page
                .optString("url")
                .takeIf { trusted && schoolUrl(it) && Uri.parse(it).host == Uri.parse(source).host }
                .orEmpty()
        stage = "create_preview"
        receive(parsed, service, bookmark, automatic)
        val mergePlan = review?.plan
        recorder?.recordAppEvent(
            "receive_completed",
            JSONObject()
                .put("service", service.name)
                .put("reviewPending", review != null)
                .put("courseCount", parsed.courses.size)
                .put("changeCount", mergePlan?.changes?.size ?: 0)
                .put("requiresReview", mergePlan?.requiresReview ?: false),
        )
        return service != Service.UPDATE
    } catch (_: TimeoutCancellationException) {
        return fail("读取超时，请检查网络或重新登录")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        recorder?.recordAppEvent(
            "exception",
            JSONObject()
                .put("stage", stage)
                .put("exceptionType", e::class.java.simpleName.take(80))
                .put("service", service?.name ?: "LOGIN"),
        )
        return fail("未读取到完整的${service?.title ?: "登录"}数据，请确认页面已加载，或开启调试检查。")
    } finally {
        busy = false
    }
}

suspend fun CampusModel.refreshDue(context: Context) {
    val link = bookmark(Service.UPDATE)?.takeIf(::schoolUrl) ?: return
    if (!due()) return
    val web = portalView(context)
    try {
        withTimeout(35000) {
            suspendCancellableCoroutine<Unit> { cont ->
                web.webViewClient =
                    object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ) = !schoolUrl(request.url.toString())

                        override fun onPageFinished(view: WebView, url: String?) {
                            if (cont.isActive) cont.resume(Unit)
                        }
                    }
                web.loadUrl(link)
            }
            delay(1200)
            if (!busy && review == null) readPage(web, Service.UPDATE, automatic = true)
        }
    } catch (_: TimeoutCancellationException) {
        updateStatus("自动更新超时，请手动刷新")
    } finally {
        web.stopLoading()
        web.destroy()
    }
}
