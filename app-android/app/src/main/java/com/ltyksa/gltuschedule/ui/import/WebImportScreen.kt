package com.ltyksa.gltuschedule.ui.import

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
import com.ltyksa.gltuschedule.campus.*
import kotlinx.coroutines.launch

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
fun WebImportScreen(model: CampusModel, service: Service?, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bookmark = remember { service?.let { model.bookmark(it) }?.takeIf(::schoolUrl) }
    var browsing by remember { mutableStateOf(bookmark != null) }
    var selectedEntry by remember { mutableStateOf(ENTRY_LIST.first().url) }
    var customUrl by remember { mutableStateOf("") }
    var progress by remember { mutableIntStateOf(0) }
    var prompt by remember { mutableStateOf(false) }
    var student by remember { mutableStateOf("") }
    val webView = remember {
        portalView(context).apply {
            webChromeClient =
                object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView, value: Int) {
                        progress = value
                    }
                }
            webViewClient =
                object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ) = request.url.scheme !in setOf("http", "https")
                }
            bookmark?.let { loadUrl(it) }
        }
    }
    DisposableEffect(webView) {
        onDispose {
            model.diagnostics = null
            webView.stopLoading()
            webView.destroy()
        }
    }
    fun read(checkOnly: Boolean = false) {
        scope.launch {
            if (
                model.readPage(
                    webView,
                    service,
                    checkOnly,
                    suppliedId = student,
                    needId = { prompt = true },
                )
            )
                onDone()
        }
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

            Button(
                onClick = {
                    val url = customUrl.trim().ifBlank { selectedEntry }
                    browsing = true
                    model.message = ""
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
            TextButton(
                onClick = {
                    browsing = false
                    webView.stopLoading()
                }
            ) {
                Text("换入口")
            }
            Text(
                when (service) {
                    null -> "登录后关联本机账号"
                    Service.CREDITS -> "打开培养方案或学分统计"
                    Service.UPDATE -> "打开个人课表并选好学期"
                    else -> "打开${service.title}结果页"
                },
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { webView.reload() }) { Icon(Icons.Default.Refresh, "刷新网页") }
        }
        if (progress < 100 || model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        AndroidView(factory = { webView }, modifier = Modifier.weight(1f).fillMaxWidth())
        if (model.message.isNotBlank())
            Text(
                model.message,
                Modifier.padding(horizontal = 14.dp),
                color = MaterialTheme.colorScheme.error,
            )
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = { if (webView.canGoBack()) webView.goBack() else browsing = false }
            ) {
                Text("后退")
            }
            if (model.debug && service != null)
                TextButton(enabled = !model.busy, onClick = { read(true) }) { Text("检查当前页") }
            Button(
                onClick = { read() },
                enabled = !model.busy && progress == 100,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    if (model.busy) "读取中…"
                    else
                        when (service) {
                            null -> "已登录，关联账号"
                            Service.UPDATE -> "预览课表"
                            else -> "同步${service.title.take(2)}"
                        }
                )
            }
        }
    }
    if (prompt)
        AlertDialog(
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
                TextButton(
                    enabled = student.matches(Regex("[A-Za-z0-9_-]{5,32}")),
                    onClick = {
                        prompt = false
                        read()
                    },
                ) {
                    Text("确认")
                }
            },
            dismissButton = { TextButton(onClick = { prompt = false }) { Text("取消") } },
        )
    model.diagnostics?.let { report ->
        val clipboard = LocalClipboardManager.current
        AlertDialog(
            onDismissRequest = { model.diagnostics = null },
            title = { Text("脱敏调试摘要") },
            text = { Text(report) },
            confirmButton = {
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(report))
                        model.diagnostics = null
                    }
                ) {
                    Text("复制摘要")
                }
            },
            dismissButton = { TextButton(onClick = { model.diagnostics = null }) { Text("关闭") } },
        )
    }
}
