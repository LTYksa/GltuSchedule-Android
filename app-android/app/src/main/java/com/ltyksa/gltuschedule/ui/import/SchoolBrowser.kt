package com.ltyksa.gltuschedule.ui.import

import android.content.Intent
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import android.webkit.WebView
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.ltyksa.gltuschedule.ui.common.ScheduleButton
import ui.feice.mochi.basic.*
import ui.feice.mochi.effect.glass.*
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

// 在按下时就让 AndroidView 优先分发后续移动，否则 MochiSheet 越过拖动阈值后会取消网页手势。
internal fun View.keepPageGestures() {
    setOnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> view.parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                view.parent?.requestDisallowInterceptTouchEvent(false)
        }
        false // 点击、滑动和多指缩放仍由 WebView 自己处理。
    }
}

@Composable
internal fun SchoolBrowser(
    webView: WebView,
    address: Uri?,
    progress: Int,
    busy: Boolean,
    back: Boolean,
    forward: Boolean,
    action: String?,
    onAction: () -> Unit,
    onClose: () -> Unit,
    status: @Composable () -> Unit,
    menu: @Composable (dismiss: () -> Unit) -> Unit,
) {
    val colors = MochiBrowserDefaults.colors()
    val sheet = rememberMochiSheetState(listOf(MochiSheetDetent.Large), MochiSheetDetent.Large)
    LaunchedEffect(sheet) { sheet.show() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.fillMaxSize().mochiSheetBackdrop(sheet).background(MaterialTheme.colorScheme.surface))
        MochiSheet(state = sheet, onDismiss = onClose, color = colors.container, grabber = true) {
            CompositionLocalProvider(LocalContentColor provides colors.title) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 18.dp).heightIn(min = MochiBrowserDefaults.HeaderHeight).padding(horizontal = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HeaderButton(onClose) { Icon(Icons.Default.Close, "关闭浏览器") }
                    Row(
                        Modifier.weight(1f).padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val https = address?.scheme == "https"
                        Icon(
                            if (https) Icons.Default.Lock else Icons.Default.Warning,
                            if (https) "HTTPS" else "连接未加密",
                            Modifier.size(14.dp),
                            tint = if (https) colors.securityIcon else colors.warningIcon,
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(address?.host ?: "教务系统", style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    HeaderButton({ webView.reload() }, !busy) { Icon(Icons.Default.Refresh, "刷新网页") }
                }
                val line = Modifier.fillMaxWidth().height(MochiBrowserDefaults.ProgressHeight)
                if (busy) MochiProgressBar(line)
                else if (progress in 1..99) MochiProgressBar(progress / 100f, line)
                status()
                val backdrop = rememberMochiBackdrop(colors.container)
                Box(Modifier.fillMaxWidth().weight(1f).imePadding()) {
                    AndroidView(
                        factory = { webView.apply { keepPageGestures() } },
                        modifier = Modifier.fillMaxSize().mochiBackdropSource(backdrop),
                    )
                    CompositionLocalProvider(LocalMochiBackdrop provides backdrop) {
                        BrowserTools(
                            modifier = Modifier.align(Alignment.BottomCenter),
                            address = address, back = back && !busy, forward = forward && !busy,
                            onBack = webView::goBack, onForward = webView::goForward,
                            action = action,
                            onAction = onAction, menu = menu,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderButton(onClick: () -> Unit, enabled: Boolean = true, content: @Composable () -> Unit) {
    MochiIconButton(
        onClick = onClick, enabled = enabled, style = MochiButtonStyle.Text,
        modifier = Modifier.size(46.dp).border(.5.dp, LocalContentColor.current.copy(alpha = .18f), CircleShape),
    ) { content() }
}

@Composable
private fun Capsule(content: @Composable RowScope.() -> Unit) {
    val tint = LocalContentColor.current
    val surface = MochiBrowserDefaults.colors().container
    Box(Modifier.clip(CircleShape).border(.5.dp, tint.copy(alpha = .24f), CircleShape)) {
        if (MochiTheme.materials.anyGlass) {
            MochiGlassSurface(
                modifier = Modifier.matchParentSize(),
                material = MochiTheme.materials.bar,
                cornerRadius = 24.dp,
            ) {}
        }
        Row(
            Modifier.background(surface.copy(alpha = if (MochiTheme.materials.anyGlass) .56f else .92f)),
            verticalAlignment = Alignment.CenterVertically, content = content,
        )
    }
}

@Composable
private fun BrowserTools(
    modifier: Modifier,
    address: Uri?,
    back: Boolean,
    forward: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    action: String?,
    onAction: () -> Unit,
    menu: @Composable (dismiss: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    // 登录重定向可能携带凭据，分享和外部打开只提供站点入口。
    val site = remember(address) {
        address?.takeIf { (it.scheme == "https" || it.scheme == "http") && !it.host.isNullOrBlank() }
            ?.let { Uri.Builder().scheme(it.scheme).authority(it.host).path("/").build() }
    }
    fun launch(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            Toast.makeText(context, "没有可用的应用", Toast.LENGTH_SHORT).show()
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
        val compact = maxWidth < 368.dp || (action != null && action.length > 4)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (compact && action != null) ScheduleButton(onClick = onAction) { Text(action) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Capsule {
                    IconButton(onClick = onBack, enabled = back) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "后退") }
                    IconButton(onClick = onForward, enabled = forward) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "前进") }
                }
                if (!compact && action != null) {
                    ScheduleButton(onClick = onAction, modifier = Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text(action, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Capsule {
                    IconButton(enabled = site != null, onClick = {
                        launch(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, site.toString())
                        }, "分享站点入口"))
                    }) { Icon(Icons.Outlined.IosShare, "分享站点入口") }
                    IconButton(enabled = site != null, onClick = {
                        launch(Intent(Intent.ACTION_VIEW, site))
                    }) { Icon(Icons.Outlined.Explore, "用浏览器打开站点入口") }
                    Box {
                        IconButton(onClick = { expanded = true }) { Icon(Icons.Default.MoreHoriz, "更多操作") }
                        DropdownMenu(
                            expanded = expanded, onDismissRequest = { expanded = false },
                            shape = MochiRoundedRectangle(20.dp),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ) { menu { expanded = false } }
                    }
                }
            }
        }
    }
}
