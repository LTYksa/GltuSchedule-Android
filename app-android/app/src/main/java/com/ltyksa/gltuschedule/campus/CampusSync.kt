package com.ltyksa.gltuschedule.campus

import android.content.Context
import android.util.Log
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebViewClient
import org.json.JSONObject
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class SyncItemState {
    PENDING,
    RUNNING,
    SUCCESS,
    FAILED,
    WAITING_REVIEW,
    INCLUDED_WITH_GRADES,
}

internal fun CampusSyncState.prepareGradeDrivenSync() = copy(
    items = items.map { item ->
        when (item.service) {
            Service.CREDITS -> item.copy(state = SyncItemState.INCLUDED_WITH_GRADES, detail = "学分随成绩读取")
            else -> item
        }
    },
)

data class SyncItem(
    val service: Service,
    val state: SyncItemState = SyncItemState.PENDING,
    val detail: String = "",
)

data class CampusSyncState(
    val active: Boolean = false,
    val authenticating: Boolean = false,
    val current: Service? = null,
    val items: List<SyncItem> = FULL_SYNC_ORDER.map { SyncItem(it) },
    val progress: Float = 0f,
    val message: String = "",
    val debugJson: String? = null,
) {
    val completed: Int
        get() = items.count { it.state == SyncItemState.SUCCESS }

    val failed: Int
        get() = items.count { it.state == SyncItemState.FAILED }

    val finished: Boolean
        get() = !active && items.none { it.state == SyncItemState.PENDING || it.state == SyncItemState.RUNNING || it.state == SyncItemState.WAITING_REVIEW }

    companion object {
        val FULL_SYNC_ORDER = listOf(Service.EXAMS, Service.GRADES, Service.CREDITS)
        val Idle = CampusSyncState()
    }
}

internal class CampusSyncLog(private val recorder: BrowserSessionRecorder?) {
    fun event(name: String, service: Service? = null, detail: String = "", source: String? = null) {
        val payload = JSONObject()
            .put("service", service?.name.orEmpty())
            .put("detail", detail.take(160))
        source?.let { payload.put("source", it) }
        recorder?.recordAppEvent(name, payload)
        Log.d("CampusSync", "$name ${service?.name.orEmpty()} ${detail.take(160)}")
    }
}

private suspend fun android.webkit.WebView.loadSchoolPage(url: String) {
    withTimeout(35_000) {
        suspendCancellableCoroutine<Unit> { continuation ->
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: android.webkit.WebView,
                    request: WebResourceRequest,
                ): Boolean = !schoolUrl(request.url.toString())

                override fun onPageFinished(view: android.webkit.WebView, finishedUrl: String?) {
                    if (continuation.isActive && schoolUrl(finishedUrl.orEmpty())) continuation.resume(Unit)
                }

                override fun onReceivedError(
                    view: android.webkit.WebView,
                    request: WebResourceRequest,
                    error: android.webkit.WebResourceError,
                ) {
                    if (continuation.isActive && request.isForMainFrame) {
                        continuation.resumeWithException(IllegalStateException("main_frame_load_failed_${error.errorCode}"))
                    }
                }
            }
            continuation.invokeOnCancellation { stopLoading() }
            loadUrl(url)
        }
    }
}

suspend fun CampusModel.runSyncQueue(
    webView: android.webkit.WebView,
    links: Map<Service, String>,
    recorder: BrowserSessionRecorder?,
    automatic: Boolean = true,
    services: List<Service> = CampusSyncState.FULL_SYNC_ORDER,
) {
    val log = CampusSyncLog(recorder)
    var state = syncState.copy(active = true, authenticating = false, message = "准备同步")
    updateSync(state)
    for ((index, service) in services.withIndex()) {
        val discoveredUrl = links[service]?.takeIf(::schoolUrl)
        val bookmarkedUrl = bookmark(service)?.takeIf(::schoolUrl)
        val url = discoveredUrl ?: bookmarkedUrl
        val baseProgress = index.toFloat() / services.size
        if (url == null) {
            val detail = "没有找到${service.title}页面"
            log.event("sync_step_failed", service, detail)
            state = state.copy(
                items = state.items.map { if (it.service == service) it.copy(state = SyncItemState.FAILED, detail = detail) else it },
                progress = (index + 1).toFloat() / services.size,
                message = detail,
            )
            updateSync(state)
            continue
        }
        log.event(
            "sync_link_selected",
            service,
            source = if (discoveredUrl != null) "portal_menu" else "bookmark",
        )
        log.event("sync_step_started", service)
        state = state.copy(
            current = service,
            progress = baseProgress,
            message = "正在同步${service.title}",
            items = state.items.map { if (it.service == service) it.copy(state = SyncItemState.RUNNING, detail = "读取中") else it },
        )
        updateSync(state)
        try {
            if (webView.url != url) {
                webView.loadSchoolPage(url)
            }
            log.event("sync_page_settle_started", service)
            webView.waitForPageContent()
            log.event("sync_page_settled", service)
            if (service == Service.GRADES) {
                log.event("grade_query_click_started", service)
                webView.submitGradeQuery(recorder)
            }
            webView.waitForPageContent()
            val read = readPage(
                webView,
                service,
                automatic = automatic,
                recorder = recorder,
            )
            if (!read && review != null) {
                state = state.copy(
                    current = service,
                    message = "等待确认课表变动",
                    items = state.items.map { if (it.service == service) it.copy(state = SyncItemState.WAITING_REVIEW, detail = "等待确认") else it },
                )
                updateSync(state)
                log.event("sync_waiting_review", service)
                while (review != null || busy) delay(200)
                if (reviewDecision != true) {
                    val detail = "课表合并未确认"
                    log.event("sync_step_failed", service, detail)
                    state = state.copy(items = state.items.map { if (it.service == service) it.copy(state = SyncItemState.FAILED, detail = detail) else it }, message = detail)
                } else {
                    log.event("sync_step_completed", service)
                    state = state.copy(items = state.items.map { if (it.service == service) it.copy(state = SyncItemState.SUCCESS, detail = "已完成") else it })
                }
            } else if (read) {
                log.event("sync_step_completed", service)
                state = state.copy(items = state.items.map { if (it.service == service) it.copy(state = SyncItemState.SUCCESS, detail = "已完成") else it })
            } else {
                val detail = message.ifBlank { "读取失败" }
                log.event("sync_step_failed", service, detail)
                state = state.copy(items = state.items.map { if (it.service == service) it.copy(state = SyncItemState.FAILED, detail = detail) else it }, message = detail)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val reason = error.message?.takeIf { it.matches(Regex("[A-Za-z][A-Za-z0-9_]{0,79}")) }
                ?: error.javaClass.simpleName
            val detail = "${service.title}同步失败（$reason）"
            log.event("sync_step_failed", service, reason)
            state = state.copy(items = state.items.map { if (it.service == service) it.copy(state = SyncItemState.FAILED, detail = detail) else it }, message = detail)
            if (error is PageSnapshotException && error.diagnosticCode.startsWith("page_content_")) {
                services.drop(index + 1).forEach { pending ->
                    val paused = "页面未就绪，同步已暂停"
                    log.event("sync_step_skipped", pending, "previous_page_not_ready")
                    state = state.copy(
                        items = state.items.map { if (it.service == pending) it.copy(state = SyncItemState.FAILED, detail = paused) else it },
                        message = paused,
                    )
                    updateSync(state)
                }
                break
            }
        }
        state = state.copy(progress = (index + 1).toFloat() / services.size, current = null)
        updateSync(state)
    }
    val failed = state.items.count { it.state == SyncItemState.FAILED }
    val summary = when {
        failed > 0 -> "同步完成，$failed 项失败"
        else -> "全部同步完成"
    }
    log.event("sync_completed", detail = summary)
    finishSync(summary, recorder?.toJson())
}

suspend fun CampusModel.runAutomaticSync(
    context: Context,
    force: Boolean = false,
    recorder: BrowserSessionRecorder? = null,
): Boolean {
    if (!due(force)) return false
    val web = portalView(context)
    web.webChromeClient = WebChromeClient()
    beginSync(false)
    try {
        val entry = portalEntry()
        val links = if (entry != null) {
            val log = CampusSyncLog(recorder)
            log.event("portal_discovery_started")
            runCatching {
                web.loadSchoolPage(entry)
                web.waitForPageContent()
                web.discoverServiceLinks(recorder)
            }.onSuccess { discovered ->
                log.event("portal_discovery_completed", detail = "discovered=${discovered.keys.joinToString(",")}")
            }.onFailure { error ->
                val reason = error.message?.takeIf { it.matches(Regex("[A-Za-z][A-Za-z0-9_]{0,79}")) }
                    ?: error.javaClass.simpleName
                log.event("portal_discovery_failed", detail = reason)
            }.getOrDefault(emptyMap())
        } else {
            CampusSyncLog(recorder).event("portal_discovery_skipped", detail = "missing")
            emptyMap()
        }
        updateSync(syncState.prepareGradeDrivenSync())
        runSyncQueue(
            web,
            links,
            recorder,
            automatic = true,
            services = listOf(Service.EXAMS, Service.GRADES),
        )
        if (recorder != null) {
            val file = File(context.cacheDir, "gltu-debug-sync-${System.currentTimeMillis()}.json")
            file.writeText(recorder.toJson())
            publishDebugFile(file)
        }
        return true
    } finally {
        web.stopLoading()
        web.destroy()
    }
}
