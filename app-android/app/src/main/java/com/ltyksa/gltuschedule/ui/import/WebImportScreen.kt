package com.ltyksa.gltuschedule.ui.import

import android.content.Intent
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import com.ltyksa.gltuschedule.campus.*
import com.ltyksa.gltuschedule.ui.common.GlassDialog
import com.ltyksa.gltuschedule.ui.common.ScheduleButton
import java.io.File
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiProgressBar

/** 教务系统入口（可切换）。 */
private data class Entry(val url: String, val note: String)

private val ENTRY_LIST =
    listOf(
        Entry("https://v.gltu.edu.cn", "学校 WebVPN（校外可用，推荐）"),
        Entry("http://jwcweb1.gltu.cn", "校内直连 · 入口一"),
        Entry("http://jwcweb2.gltu.cn", "校内直连 · 入口二"),
        Entry("http://jwcweb3.gltu.cn", "校内直连 · 入口三"),
        Entry("http://jwcweb4.gltu.cn", "校内直连 · 入口四"),
        Entry("http://jwcweb5.gltu.cn", "校内直连 · 入口五"),
        Entry("http://jwcweb6.gltu.cn", "校内直连 · 入口六"),
    )

@Composable
fun WebImportScreen(model: CampusModel, service: Service?, fullSync: Boolean = false, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bookmark = remember {
        if (fullSync) model.portalEntry()
        else if (service == Service.UPDATE) "https://v.gltu.edu.cn"
        else service?.let { model.bookmark(it) }?.takeIf(::schoolUrl)
    }
    var browsing by remember { mutableStateOf(bookmark != null || (fullSync && model.bound)) }
    var selectedEntry by remember { mutableStateOf(ENTRY_LIST.first().url) }
    var customUrl by remember { mutableStateOf("") }
    var progress by remember { mutableIntStateOf(0) }
    var prompt by remember { mutableStateOf(false) }
    var student by remember { mutableStateOf("") }
    var fullSyncStarted by remember { mutableStateOf(false) }
    val recorder = remember { BrowserSessionRecorder(context) }
    var recording by remember { mutableStateOf(model.debug) }
    val webView = remember {
        portalView(context).apply {
            if (recording) recorder.start()
            webChromeClient =
                object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView, value: Int) {
                        progress = value
                    }

                    override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                        if (recorder.active)
                            recorder.recordConsole(
                                message.message(),
                                message.sourceId(),
                                message.lineNumber(),
                                message.messageLevel().name,
                            )
                        return true
                    }

                    override fun onCreateWindow(
                        view: WebView?,
                        isDialog: Boolean,
                        isUserGesture: Boolean,
                        resultMsg: android.os.Message?,
                    ): Boolean {
                        val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                        val popup = portalView(view?.context ?: context)
                        popup.webViewClient =
                            object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    popupView: WebView,
                                    request: WebResourceRequest,
                                ): Boolean {
                                    view?.loadUrl(request.url.toString())
                                    popup.destroy()
                                    return true
                                }

                            }
                        transport.webView = popup
                        resultMsg.sendToTarget()
                        return true
                    }
                }
            webViewClient =
                object : WebViewClient() {
                    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                        if (recorder.active) recorder.recordNavigationStart(url.orEmpty())
                    }

                    override fun onPageFinished(view: WebView, url: String?) {
                        if (recorder.active) scope.launch { recorder.capture(view, "page_loaded") }
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ) = request.url.scheme !in setOf("http", "https")

                    override fun shouldInterceptRequest(
                        view: WebView,
                        request: WebResourceRequest,
                    ): WebResourceResponse? {
                        if (recorder.active) recorder.recordRequest(request)
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError,
                    ) {
                        if (recorder.active && request.isForMainFrame)
                            recorder.recordError(request.url.toString(), error.description?.toString().orEmpty(), error.errorCode)
                        super.onReceivedError(view, request, error)
                    }
                }
            bookmark?.let { loadUrl(it) }
        }
    }
    DisposableEffect(webView) {
        onDispose {
            model.diagnostics = null
            webView.stopLoading()
            webView.destroy()
            recorder.stop()
        }
    }
    LaunchedEffect(webView, recording) {
        if (!recording) return@LaunchedEffect
        while (isActive && recorder.active) {
            val poll = recorder.poll(webView)
            if (poll.changed) {
                kotlinx.coroutines.delay(350)
                recorder.capture(webView, "interaction")
            }
            kotlinx.coroutines.delay(250)
        }
    }
    LaunchedEffect(model.debug) {
        if (model.debug && !recorder.active) {
            recorder.start(webView.url.orEmpty())
            recording = true
            if (!webView.url.isNullOrBlank()) recorder.capture(webView, "debug_enabled")
        }
    }
    fun startFullSync() {
        if (fullSyncStarted) return
        fullSyncStarted = true
        scope.launch {
            model.beginSync(false)
            model.updateSync(model.syncState.prepareGradeDrivenSync())
            val links = runCatching {
                webView.waitForPageContent()
                webView.discoverServiceLinks(recorder)
            }.getOrDefault(emptyMap())
            model.runSyncQueue(
                webView,
                links,
                recorder,
                automatic = true,
                services = listOf(Service.EXAMS, Service.GRADES),
            )
            if (model.debug && recorder.hasData()) {
                val file = File(context.cacheDir, "gltu-debug-sync-${System.currentTimeMillis()}.json")
                file.writeText(recorder.toJson())
                model.publishDebugFile(file)
            }
            onDone()
        }
    }

    fun markAndReadCurrentPage() {
        val markedService = Service.UPDATE
        val currentUrl = webView.url.orEmpty()
        if (!schoolUrl(currentUrl) || model.syncState.active) return
        scope.launch {
            model.updateSync(
                model.syncState.copy(
                    active = true,
                    current = markedService,
                    progress = 0f,
                    message = "等待当前页面加载完成",
                ),
            )
            try {
                webView.waitForPageContent()
                if (!webView.isServicePage(markedService)) {
                    model.finishSync("当前页不是${markedService.title}页面，请先打开对应页面")
                    recorder.recordAppEvent(
                        "manual_service_mark_rejected",
                        org.json.JSONObject().put("service", markedService.name),
                    )
                    return@launch
                }
                if (!model.saveServiceBookmark(markedService, currentUrl)) {
                    model.finishSync("当前地址不是学校教务页面")
                    return@launch
                }
                recorder.recordAppEvent(
                    "manual_service_marked",
                    org.json.JSONObject().put("service", markedService.name).put("url", currentUrl),
                )
                model.runSyncQueue(
                    webView,
                    mapOf(markedService to currentUrl),
                    recorder,
                    automatic = true,
                    services = listOf(markedService),
                )
                if (model.debug && recorder.hasData()) {
                    val file = File(context.cacheDir, "gltu-debug-sync-${System.currentTimeMillis()}.json")
                    file.writeText(recorder.toJson())
                    model.publishDebugFile(file)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                model.finishSync("当前页面未加载稳定，请等待后重试")
            }
        }
    }

    fun read(checkOnly: Boolean = false) {
        scope.launch {
            val associated = model.readPage(
                webView,
                service,
                checkOnly,
                suppliedId = student,
                recorder = recorder,
                needId = { prompt = true },
            )
            if (!associated) return@launch
            if (fullSync && service == null) startFullSync() else onDone()
        }
    }

    LaunchedEffect(fullSync, browsing, bookmark, progress) {
        if (fullSync && model.bound && browsing && progress == 0 && webView.url.isNullOrBlank()) {
            startFullSync()
        }
        if (fullSync && model.bound && browsing && progress >= 100 && !fullSyncStarted) {
            startFullSync()
        }
    }

    fun exportSession() {
        val file = File(context.cacheDir, "gltu-debug-session-${System.currentTimeMillis()}.json")
        file.writeText(recorder.toJson())
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/json"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "导出 Debug 文件"))
    }
    if (!browsing) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "桂林旅游学院 · 正方教务",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                if (service == null) "请在学校网页完成登录。应用只关联本地资料，不保存教务密码。"
                else
                    "登录后打开「${if(service == Service.CREDITS) "培养方案或学分统计" else service.title}」对应的查询结果。请确认账号和学期。"
            )
            Text(
                "选择教务系统入口",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )

            // 入口列表（整行可选，不会横向溢出）
            Card(modifier = Modifier.fillMaxWidth()) {
                Column {
                    ENTRY_LIST.forEachIndexed { idx, entry ->
                        val selected = selectedEntry == entry.url
                        Row(
                            modifier =
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        selectedEntry = entry.url
                                        customUrl = ""
                                    }
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (selected) Icons.Filled.CheckCircle
                                else Icons.Filled.RadioButtonUnchecked,
                                contentDescription = null,
                                tint =
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.size(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    entry.url.removePrefix("http://").removePrefix("https://"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight =
                                        if (selected) FontWeight.Bold else FontWeight.Normal,
                                )
                                Text(
                                    entry.note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (idx != ENTRY_LIST.lastIndex) {
                            androidx.compose.material3.HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                    }
                }
            }

            if (service == Service.UPDATE)
                OutlinedTextField(
                    value = customUrl,
                    onValueChange = { customUrl = it },
                    label = { Text("或手动输入教务系统网址（可留空）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

            ScheduleButton(
                onClick = {
                    val url = customUrl.trim().ifBlank { selectedEntry }
                    browsing = true
                    model.message = ""
                    if (model.debug && !recorder.active) {
                        recorder.start(url)
                        recording = true
                    }
                    webView.loadUrl(
                        if (url.startsWith("https://") || url.startsWith("http://")) url
                        else "https://$url"
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("进入教务系统")
            }
        }
        return
    }
    BackHandler(enabled = model.review == null) {
        if (webView.canGoBack()) webView.goBack() else browsing = false
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ScheduleButton(style = MochiButtonStyle.Text,
                onClick = {
                    browsing = false
                    webView.stopLoading()
                }
            ) {
                Text("换入口")
            }
            Text(
                when {
                    fullSync -> "登录后自动同步课表、考试、成绩和学分"
                    service == null -> "登录后关联本机账号"
                    service == Service.CREDITS -> "打开培养方案或学分统计"
                    service == Service.UPDATE -> "打开个人课表并选好学期"
                    else -> "打开${service.title}结果页"
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            MochiIconButton(onClick = { webView.reload() }) { Icon(Icons.Default.Refresh, "刷新网页") }
        }
        when {
            model.busy || model.syncState.active -> MochiProgressBar(Modifier.fillMaxWidth())
            progress < 100 -> MochiProgressBar(progress / 100f, Modifier.fillMaxWidth())
        }
        if (model.syncState.active || model.syncState.finished) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                Text(model.syncState.message, style = MaterialTheme.typography.bodySmall)
                if (model.syncState.items.any { it.state == SyncItemState.FAILED })
                    Text(
                        model.syncState.items.filter { it.state == SyncItemState.FAILED }.joinToString("、") { it.service.title },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
            }
        }
        if (service == Service.UPDATE) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("手动标记当前页", style = MaterialTheme.typography.labelMedium)
                ScheduleButton(
                    enabled = !model.syncState.active && progress >= 100 && schoolUrl(webView.url.orEmpty()),
                    onClick = ::markAndReadCurrentPage,
                    modifier = Modifier.weight(1f),
                ) { Text("保存地址并解析") }
            }
        }
        AndroidView(factory = { webView }, modifier = Modifier.weight(1f).fillMaxWidth())
        if (model.message.isNotBlank())
            Text(
                model.message,
                Modifier.padding(horizontal = 14.dp),
                color = MaterialTheme.colorScheme.error,
            )
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            ScheduleButton(style = MochiButtonStyle.Text,
                onClick = { if (webView.canGoBack()) webView.goBack() else browsing = false }
            ) {
                Text("后退")
            }
            if (model.debug && service != null)
                ScheduleButton(style = MochiButtonStyle.Text, enabled = !model.busy, onClick = { read(true) }) { Text("检查当前页") }
            if (model.debug) {
                ScheduleButton(style = MochiButtonStyle.Text,
                    onClick = {
                        if (recorder.active) {
                            recorder.stop()
                            recording = false
                        } else {
                            recorder.start(webView.url.orEmpty())
                            recording = true
                            scope.launch { recorder.capture(webView, "recording_started") }
                        }
                    },
                ) { Text(if (recorder.active) "停止记录" else "开始记录") }
                ScheduleButton(style = MochiButtonStyle.Text, enabled = recorder.hasData(), onClick = ::exportSession) { Text("导出 Debug 文件") }
            }
            ScheduleButton(
                onClick = { read() },
                enabled = !model.busy && progress == 100,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    if (model.busy) "读取中…"
                    else
                        when (service) {
                            null -> if (fullSync) "登录并同步全部" else "已登录，关联账号"
                            Service.UPDATE -> "预览课表"
                            else -> "同步${service.title.take(2)}"
                        }
                )
            }
        }
    }
    if (prompt)
        GlassDialog(
            onDismissRequest = { prompt = false },
            title = { Text("确认本地账号") },
            text = {
                Column {
                    Text("网页没有显示学号。请填写当前登录的学号，用来区分本机上的不同账号。")
                    OutlinedTextField(
                        student,
                        { student = it.trim() },
                        singleLine = true,
                        label = { Text("学号") },
                    )
                }
            },
            confirmButton = {
                ScheduleButton(style = MochiButtonStyle.Text,
                    enabled = student.matches(Regex("[A-Za-z0-9_-]{5,32}")),
                    onClick = {
                        prompt = false
                        read()
                    },
                ) {
                    Text("确认")
                }
            },
            dismissButton = { ScheduleButton(style = MochiButtonStyle.Text, onClick = { prompt = false }) { Text("取消") } },
        )
    model.diagnostics?.let { report ->
        val clipboard = LocalClipboardManager.current
        GlassDialog(
            onDismissRequest = { model.diagnostics = null },
            title = { Text("网页调试快照") },
            text = {
                Column(
                    Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())
                ) {
                    Text(report)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScheduleButton(style = MochiButtonStyle.Text,
                        onClick = {
                            clipboard.setText(AnnotatedString(report))
                            model.diagnostics = null
                        }
                    ) {
                        Text("复制全部")
                    }
                    ScheduleButton(style = MochiButtonStyle.Text,
                        onClick = {
                            val file = File(context.cacheDir, "gltu-web-debug-${System.currentTimeMillis()}.txt")
                            file.writeText(report)
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.fileprovider",
                                file,
                            )
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "分享网页调试信息"))
                        }
                    ) {
                        Text("分享文件")
                    }
                }
            },
            dismissButton = { ScheduleButton(style = MochiButtonStyle.Text, onClick = { model.diagnostics = null }) { Text("关闭") } },
        )
    }
}
