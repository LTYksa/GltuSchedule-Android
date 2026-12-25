package com.ltyksa.gltuschedule.campus

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.*
import com.ltyksa.gltuschedule.import.WebTimetableParser
import kotlin.coroutines.resume
import kotlinx.coroutines.*
import org.json.JSONTokener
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

private fun decodeJavascriptObject(raw: String): JSONObject? =
    runCatching {
        when (val decoded = JSONTokener(raw).nextValue()) {
            is JSONObject -> decoded
            is String -> runCatching { JSONObject(decoded) }.getOrNull()
            else -> null
        }
    }.getOrNull()

private suspend fun WebView.snapshot(service: Service?, debug: Boolean): JSONObject {
    val script =
        withContext(Dispatchers.IO) {
            context.assets.open("campus.js").bufferedReader().use { it.readText() }
        }
    val kind = service?.name ?: "LOGIN"
    val inspect = debug || !schoolUrl(url.orEmpty())
    val raw = try {
        evaluate(
            "try { $script('$kind',$inspect) } " +
                "catch (error) { ({snapshotError: error && error.name || 'JavaScriptError'}) }"
        )
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        "null"
    }
    val result = decodeJavascriptObject(raw)
    if (result == null || result.has("snapshotError")) {
        val fallback = fallbackSnapshot(service)
        if (fallback != null) {
            fallback.put("snapshotWarning", if (result == null) "snapshot_decode_failed" else result.optString("snapshotError"))
            return fallback
        }
        throw PageSnapshotException(if (result == null) "snapshot_decode_failed" else "snapshot_script_failed")
    }
    val ticket = result.optString("ticket")
    if (ticket.matches(Regex("gltu_[0-9]+"))) {
        repeat(85) {
            delay(200)
            val value = try {
                evaluate("(function(){let v=window['$ticket']; if(v) delete window['$ticket'];return v;})()")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                result.put("incomplete", true)
                result.put("snapshotError", error.javaClass.simpleName)
                return result
            }
            if (value != "null") {
                val data = decodeJavascriptObject(value)
                if (data == null) {
                    result.put("incomplete", true)
                    result.put("snapshotError", "interface_result_decode_failed")
                    return result
                }
                data.keys().forEach { result.put(it, data.get(it)) }
                return result
            }
        }
        result.put("incomplete", true)
        result.put("snapshotError", "interface_result_timeout")
    }
    return result
}

suspend fun WebView.discoverServiceLinks(recorder: BrowserSessionRecorder? = null): Map<Service, String> {
    val page = snapshot(null, false)
    val links = page.optJSONObject("links") ?: return emptyMap()
    val discovered = Service.entries.mapNotNull { service ->
        links.optString(service.name).takeIf(::schoolUrl)?.let { service to it }
    }.toMap()
    val diagnostics = page.optJSONObject("linkDiagnostics") ?: JSONObject()
    recorder?.recordAppEvent(
        "service_link_discovery",
        JSONObject()
            .put("discovered", discovered.keys.joinToString(","))
            .put("anchorCount", diagnostics.optInt("anchorCount"))
            .put("routeMatches", diagnostics.optJSONObject("routeMatches") ?: JSONObject())
            .put("labelMatches", diagnostics.optJSONObject("labelMatches") ?: JSONObject()),
    )
    return discovered
}

suspend fun WebView.waitUntilLoaded(timeoutMillis: Long = 30_000) {
    withTimeout(timeoutMillis) {
        while (progress < 100) delay(100)
        delay(700)
    }
}

suspend fun WebView.waitForPageContent(timeoutMillis: Long = 25_000) {
    try {
        withTimeout(timeoutMillis) {
            var previous = ""
            var stableSamples = 0
            val startedAt = android.os.SystemClock.elapsedRealtime()
            while (true) {
                val raw = evaluate(
                    "(function(){var body=document.body;var active=window.jQuery&&Number(window.jQuery.active)||0;" +
                        "return JSON.stringify({ready:document.readyState==='complete',text:body?(body.innerText||'').length:0," +
                        "html:body?body.innerHTML.length:0,active:active});})()"
                )
                val sample = decodeJavascriptObject(raw) ?: throw PageSnapshotException("page_state_decode_failed")
                val state = "${sample.optInt("text")}:${sample.optInt("html")}:${sample.optInt("active")}:${sample.optBoolean("ready")}"
                if (state == previous && sample.optBoolean("ready") && sample.optInt("active") == 0) stableSamples++ else stableSamples = 0
                previous = state
                if (stableSamples >= 4 && android.os.SystemClock.elapsedRealtime() - startedAt >= 3_000) return@withTimeout
                delay(500)
            }
        }
    } catch (_: TimeoutCancellationException) {
        throw PageSnapshotException("page_content_timeout")
    }
}

suspend fun WebView.submitGradeQuery(recorder: BrowserSessionRecorder?) {
    val raw = evaluate(
        "(function(){var docs=[document];for(var i=0;i<docs.length;i++){var frames=docs[i].querySelectorAll('iframe,frame');" +
            "for(var j=0;j<frames.length;j++){try{if(frames[j].contentDocument&&!docs.includes(frames[j].contentDocument))docs.push(frames[j].contentDocument);}catch(_){}}}" +
            "if(!(/成绩查询|学生成绩/i.test(document.title||'')||/cjcx/i.test(location.pathname)))return JSON.stringify({found:false,reason:'not_grade_page'});" +
            "var candidates=[];for(var i=0;i<docs.length;i++){candidates.push.apply(candidates,docs[i].querySelectorAll('button,input[type=button],input[type=submit],a'));}" +
            "var visible=candidates.filter(function(el){try{return el.getClientRects().length>0&&!el.disabled;}catch(_){return false;}});" +
            "var target=visible.find(function(el){var label=(el.innerText||el.textContent||el.value||el.getAttribute('aria-label')||'').replace(/\\s/g,'');return /^(查询|查询成绩|查询全部)$/.test(label);});" +
            "if(!target)return JSON.stringify({found:false});target.click();return JSON.stringify({found:true});})()"
    )
    val result = decodeJavascriptObject(raw) ?: JSONObject()
    recorder?.recordAppEvent(
        "grade_query_submitted",
        JSONObject()
            .put("found", result.optBoolean("found"))
            .put("clicked", result.optBoolean("found")),
    )
}

suspend fun WebView.isServicePage(service: Service): Boolean {
    val raw = evaluate(
        "(function(){var path=location.pathname||'';var title=document.title||'';var checks={" +
            "UPDATE:/xskbcx_cx(?:XskbcxIndex|Xsgrkb)\\.html$/i," +
            "EXAMS:/kscx_cxXsksxxIndex\\.html$/i," +
            "GRADES:/cjcx_cxXsgrcj\\.html$/i," +
            "CREDITS:/[a-z0-9_]*(?:pyfa|xfyq|bysh)[a-z0-9_]*\\.html$/i};" +
            "var labels={UPDATE:/个人课表|我的课表|学生课表/i,EXAMS:/考试信息|考试查询/i," +
            "GRADES:/成绩查询|学生成绩/i,CREDITS:/培养方案|学分统计|毕业审核/i};" +
            "return JSON.stringify({matched:checks['${service.name}'].test(path)||labels['${service.name}'].test(title)});})()"
    )
    return decodeJavascriptObject(raw)?.optBoolean("matched") == true
}

private suspend fun WebView.fallbackSnapshot(service: Service?): JSONObject? {
    val kind = service?.name ?: "LOGIN"
    val raw = try {
        evaluate(
            "(function(){" +
                "var body=document.body;" +
                "if(!body)return {html:'',url:location.href,login:false};" +
                "var docs=[document];" +
                "for(var i=0;i<docs.length;i++){var frames=docs[i].querySelectorAll('iframe,frame');for(var j=0;j<frames.length;j++){try{if(frames[j].contentDocument&&!docs.includes(frames[j].contentDocument))docs.push(frames[j].contentDocument);}catch(_){}}}" +
                "var student='';" +
                "var login=false;" +
                "for(var i=0;i<docs.length;i++){var doc=docs[i];var id=doc.querySelector('#xh_id,#xh,input[name=xh_id]');var label=(doc.body&&doc.body.innerText||'').match(/学号\\s*[:：]\\s*([a-zA-Z0-9_-]{5,32})/);student=(id&&(id.value||id.textContent.trim()))||(label&&label[1])||student;login=login||Array.from(doc.querySelectorAll('input[type=password]')).some(function(input){try{return !input.disabled&&!input.hidden&&input.getClientRects().length>0;}catch(_){return true;}});}" +
                "var year=(document.querySelector('#xnm')||{}).value||'';var season=(document.querySelector('#xqm')||{}).value||'';var term=/^\\d{4}$/.test(year)&&['3','12','1','2'].includes(season)?year+'-'+(Number(year)+1)+' 第'+(['3','1'].includes(season)?'1':'2')+'学期':'';" +
                "var title=document.title||'';var labels={UPDATE:/个人课表|我的课表|学生课表/i,GRADES:/成绩查询|学生成绩/i,EXAMS:/考试信息|考试查询/i,CREDITS:/培养方案|学分统计|毕业审核/i};var recognized=!!(labels['$kind']&&labels['$kind'].test(title));" +
                "var copy=body.cloneNode(true);" +
                "copy.querySelectorAll('script,style,input,textarea,button,noscript,svg,img,iframe,frame').forEach(function(node){node.remove();});" +
                "return {html:copy.innerHTML,url:location.href,title:title,term:term,student:student,login:login,routeMatched:false,recognizedByTitle:recognized,snapshotWarning:'snapshot_fallback_used'};" +
            "})()"
        )
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        return null
    }
    return decodeJavascriptObject(raw)
}

internal class PageSnapshotException(val diagnosticCode: String) : IllegalStateException(diagnosticCode)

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
    val pageDetails = JSONObject()
    fun fail(reason: String, details: JSONObject = JSONObject()): Boolean {
        recorder?.recordAppEvent(
            "read_failed",
            JSONObject()
                .put("stage", stage)
                .put("service", service?.name ?: "LOGIN")
                .put("reason", reason)
                .put("pageTitle", details.optString("pageTitle"))
                .put("pageUrl", details.optString("pageUrl"))
                .put("routeMatched", details.optBoolean("routeMatched"))
                .put("recognizedByTitle", details.optBoolean("recognizedByTitle"))
                .put("loginPage", details.optBoolean("loginPage"))
                .put("studentDetected", details.optBoolean("studentDetected"))
                .put("accountMatched", details.optBoolean("accountMatched"))
                .put("hasJson", details.optBoolean("hasJson"))
                .put("incomplete", details.optBoolean("incomplete"))
                .put("snapshotError", details.optString("snapshotError"))
                .put("snapshotWarning", details.optString("snapshotWarning"))
                .put("exceptionType", details.optString("exceptionType"))
                .put("diagnosticCode", details.optString("diagnosticCode"))
                .put("htmlCharacters", details.optInt("htmlCharacters"))
                .put("courseCount", details.optInt("courseCount")),
        )
        message = reason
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
                .put("pageTitle", page.optString("title"))
                .put("pageUrl", page.optString("url", source))
                .put("routeMatched", page.optBoolean("routeMatched"))
                .put("recognizedByTitle", page.optBoolean("recognizedByTitle"))
                .put("snapshotError", page.optString("snapshotError"))
                .put("snapshotWarning", page.optString("snapshotWarning"))
                .put("studentDetected", page.optString("student").isNotBlank())
                .put("readyState", page.optJSONObject("debug")?.optJSONObject("page")?.optString("readyState").orEmpty()),
        )
        pageDetails
            .put("pageTitle", page.optString("title"))
            .put("pageUrl", page.optString("url", source))
            .put("routeMatched", page.optBoolean("routeMatched"))
            .put("recognizedByTitle", page.optBoolean("recognizedByTitle"))
            .put("loginPage", page.optBoolean("login"))
            .put("snapshotError", page.optString("snapshotError"))
            .put("snapshotWarning", page.optString("snapshotWarning"))
            .put("accountMatched", false)
            .put("studentDetected", page.optString("student").isNotBlank())
            .put("hasJson", json.isNotBlank())
            .put("incomplete", page.optBoolean("incomplete"))
            .put("htmlCharacters", html.length)
        if (view.url != source) return fail("网页已跳转，请在结果页重试", pageDetails)
        if (page.optBoolean("login")) {
            if (!inspect) expired()
            return fail("登录已失效，请在学校网页重新登录", pageDetails)
        }
        val interfaceIncomplete = page.optBoolean("incomplete")
        if (interfaceIncomplete && service != Service.UPDATE)
            return fail("分页数据未读完整，已保留原有记录。请重新查询。", pageDetails)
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
        pageDetails.put("accountMatched", matches(detected))
        if (automatic && !matches(detected))
            return fail("无法核实账号，请手动刷新", pageDetails)
        if (service == null) {
            val student = detected.ifBlank { suppliedId }
            if (student.isBlank()) {
                needId()
                return false
            }
            bind(student)
            savePortalEntry(source)
            return true
        }
        if (trusted && detected.isNotEmpty() && owner != "local" && !matches(detected)) {
            expired()
            return fail("学校账号已变更，请从校园生活重新关联账号", pageDetails)
        }
        val account = if (trusted) detected.ifBlank { suppliedId } else ""
        if (trusted && account.isBlank() && (service != Service.UPDATE || owner != "local")) {
            needId()
            return false
        }
        if (account.isNotEmpty() && bound && !matches(account)) return fail("学号与当前账号不一致，请切换学校账号", pageDetails)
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
        if (interfaceIncomplete && (service != Service.UPDATE || parsed.courses.isEmpty())) {
            pageDetails.put("courseCount", parsed.courses.size)
            return fail("课表接口数据未读取完整，且页面内容无法解析。请重新查询课表。", pageDetails)
        }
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
        if (owner != profile) return fail("账号已切换，请重试", pageDetails)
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
        return service != Service.UPDATE || (automatic && review == null)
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
                .put(
                    "diagnosticCode",
                    (e as? PageSnapshotException)?.diagnosticCode
                        ?: if (stage == "parse_page" && e is IllegalArgumentException) "parse_validation_failed"
                        else "unexpected_exception",
                )
                .put("reason", e.message.orEmpty().takeIf { it in setOf("结果为空或分页未加载完整", "分页数据未完整加载", "部分记录未能解析", "课表页面没有可识别的课程") }.orEmpty())
                .put("service", service?.name ?: "LOGIN"),
        )
        pageDetails.put("exceptionType", e::class.java.simpleName)
        pageDetails.put("diagnosticCode", if (stage == "parse_page" && e is IllegalArgumentException) "parse_validation_failed" else "unexpected_exception")
        return fail("未读取到完整的${service?.title ?: "登录"}数据，请确认页面已加载，或开启调试检查。", pageDetails)
    } finally {
        busy = false
    }
}

suspend fun CampusModel.refreshDue(context: Context) {
    runCatching { runAutomaticSync(context) }
        .onFailure { updateStatus("自动更新失败，请手动刷新") }
}
