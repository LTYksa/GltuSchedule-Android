package com.ltyksa.gltuschedule.campus

import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import ui.feice.mochi.shape.MochiRoundedRectangle
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ltyksa.gltuschedule.notification.ClassReminderScheduler
import com.ltyksa.gltuschedule.ui.common.ScheduleButton
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSwitch

private fun Double.pretty() = "%.2f".format(java.util.Locale.ROOT, this).trimEnd('0').trimEnd('.')

@Composable
private fun ServiceCard(
    service: Service,
    icon: ImageVector,
    tint: Color,
    headline: String,
    note: String,
    modifier: Modifier,
    open: (Service) -> Unit,
) {
    Surface(
        onClick = { open(service) },
        modifier = modifier,
        shape = MochiRoundedRectangle(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(36.dp).background(tint.copy(alpha = .14f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, null, tint = tint, modifier = Modifier.size(21.dp))
                }
                Spacer(Modifier.weight(1f))
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    null,
                    tint = MaterialTheme.colorScheme.outline,
                )
            }
            Text(
                service.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                headline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                note,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun CampusScreen(
    model: CampusModel,
    service: Service?,
    open: (Service) -> Unit,
    portal: (Service?, Boolean) -> Unit,
) {
    key(model.owner) {
        val exams by remember { model.exams() }.collectAsStateWithLifecycle(emptyList())
        val grades by remember { model.grades() }.collectAsStateWithLifecycle(emptyList())
        val targets by remember { model.targets() }.collectAsStateWithLifecycle(emptyList())
        var editor by remember { mutableStateOf<Exam?>(null) }
        var term by rememberSaveable { mutableStateOf("") }
        val terms = grades.map { it.term }.distinct()
        val current = term.takeIf { it in terms } ?: terms.firstOrNull().orEmpty()
        val selected = grades.filter { it.term == current }
        val next =
            exams.firstOrNull {
                (it.end.ifBlank { it.start }) >= LocalDateTime.now().toString().take(16)
            }
        val colors = MaterialTheme.colorScheme
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val earned = grades.earned()
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (service == null) {
                item {
                    Surface(
                        onClick = { portal(null, true) },
                        shape = MochiRoundedRectangle(22.dp),
                        color = colors.primaryContainer,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.School, null, Modifier.size(34.dp))
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(
                                    "桂林旅游学院",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    if (model.bound) model.status else "学校登录 · " + model.status,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "学校登录")
                        }
                    }
                }
                if (model.syncState.active || model.syncState.finished) {
                    item {
                        Surface(
                            Modifier.fillMaxWidth(),
                            shape = MochiRoundedRectangle(18.dp),
                            color = colors.surfaceContainerLow,
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("校园信息同步", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    Text("${(model.syncState.progress * 100).toInt()}%", style = MaterialTheme.typography.labelLarge)
                                }
                                LinearProgressIndicator(
                                    progress = { model.syncState.progress },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                Text(model.syncState.message, style = MaterialTheme.typography.bodySmall)
                                model.syncState.items.forEach { item ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            "${when (item.state) {
                                                SyncItemState.SUCCESS -> "✓"
                                                SyncItemState.FAILED -> "!"
                                                SyncItemState.RUNNING -> "…"
                                                SyncItemState.WAITING_REVIEW -> "?"
                                                SyncItemState.PENDING -> "·"
                                                SyncItemState.INCLUDED_WITH_GRADES -> "↳"
                                            }} ${item.service.title}${item.detail.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (item.state == SyncItemState.FAILED) colors.error else colors.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (item.state == SyncItemState.FAILED) {
                                            ScheduleButton(style = MochiButtonStyle.Text,
                                                enabled = !model.syncState.active,
                                                onClick = { portal(item.service, false) },
                                            ) { Text("重试") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ServiceCard(
                            Service.EXAMS,
                            Icons.AutoMirrored.Filled.EventNote,
                            Color(0xFFD57936),
                            next?.subject ?: "暂无待考科目",
                            next?.start?.drop(5)?.replace('T', ' ') ?: "同步或手动添加",
                            Modifier.weight(1f),
                            open,
                        )
                        ServiceCard(
                            Service.GRADES,
                            Icons.Default.Leaderboard,
                            Color(0xFF5089D7),
                            if (grades.isEmpty()) "按学期查看" else "${selected.size} 门课程",
                            current.ifBlank { "成绩与绩点" },
                            Modifier.weight(1f),
                            open,
                        )
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ServiceCard(
                            Service.CREDITS,
                            Icons.Default.WorkspacePremium,
                            Color(0xFF9471CF),
                            if (grades.isEmpty()) "查看修读进度" else "已获 ${earned.pretty()} 学分",
                            if (targets.isEmpty()) "培养方案" else "${targets.size} 项学分要求",
                            Modifier.weight(1f),
                            open,
                        )
                        ServiceCard(
                            Service.UPDATE,
                            Icons.Default.Refresh,
                            MaterialTheme.colorScheme.primary,
                            "同步与自动检查",
                            model.lastUpdate.ifBlank { "查看更新记录" },
                            Modifier.weight(1f),
                            open,
                        )
                    }
                }
                item {
                    ListItem(
                        headlineContent = { Text("教务适配调试") },
                        supportingContent = {
                            Text(if (model.debug) "记录页面结构、读取阶段和解析结果，导出脱敏 Debug 文件" else "遇到解析问题时开启，仅本次使用")
                        },
                        trailingContent = { MochiSwitch(model.debug, { model.debug = it }) },
                    )
                    if (model.debug && model.bound) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ScheduleButton(style = MochiButtonStyle.Text,
                                enabled = !model.syncState.active,
                                onClick = {
                                    scope.launch {
                                        val recorder = BrowserSessionRecorder(context)
                                        recorder.start(model.bookmark(Service.UPDATE).orEmpty())
                                        if (!model.runAutomaticSync(context, force = true, recorder = recorder)) {
                                            model.message = "没有可用的课表书签，无法模拟自动更新"
                                        }
                                    }
                                },
                            ) { Text("模拟自动更新") }
                            model.debugFile?.let { file ->
                                ScheduleButton(style = MochiButtonStyle.Text, onClick = {
                                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/json"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "分享 Debug 文件"))
                                }) { Text("分享 Debug") }
                            }
                        }
                    }
                    if (model.bound || model.owner != "local")
                        ScheduleButton(style = MochiButtonStyle.Text, onClick = model::signOut, enabled = !model.busy) {
                            Text("退出学校账号")
                        }
                }
            } else {
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (model.bound) model.status else "正方教务 · 请登录",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        ScheduleButton(style = MochiButtonStyle.Tonal, onClick = { portal(service, false) }, enabled = !model.busy) {
                            Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                            Text(
                                when (service) {
                                    Service.CREDITS -> " 同步培养方案"
                                    Service.UPDATE -> " 更新课表"
                                    else -> " 刷新"
                                }
                            )
                        }
                    }
                }
            }
            if (model.message.isNotEmpty())
                item {
                    Text(
                        model.message,
                        color = colors.primary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            when (service) {
                null -> Unit
                Service.EXAMS -> {
                    item {
                        ScheduleButton(style = MochiButtonStyle.Outlined,
                            onClick = {
                                val t =
                                    LocalDateTime.now()
                                        .plusDays(1)
                                        .withHour(9)
                                        .withMinute(0)
                                        .withSecond(0)
                                        .withNano(0)
                                editor =
                                    Exam(
                                        model.owner,
                                        UUID.randomUUID().toString(),
                                        "",
                                        t.toString(),
                                        t.plusHours(2).toString(),
                                        "",
                                        "",
                                    )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("＋ 添加考试")
                        }
                        if (!ClassReminderScheduler.canScheduleExactAlarms(context))
                            Text("未开启精确闹钟，考试提醒可能延迟。", style = MaterialTheme.typography.bodySmall)
                    }
                    if (exams.isEmpty()) item { Hint("还没有考试安排", "同步教务考试或手动添加，日课表和周课表会一起显示。") }
                    items(exams, key = { it.key }) { exam ->
                        val now = LocalDateTime.now().toString().take(16)
                        val state =
                            when {
                                exam.start > now -> "待考"
                                exam.end > now -> "进行中"
                                exam.end.isNotBlank() -> "已结束"
                                else -> "已开始"
                            }
                        Surface(
                            onClick = { editor = exam },
                            shape = MochiRoundedRectangle(18.dp),
                            color = colors.surfaceContainerLow,
                        ) {
                            Column(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("${exam.subject} · $state", fontWeight = FontWeight.Bold)
                                Text(
                                    exam.start.replace('T', ' ') +
                                        if (exam.end.isBlank()) "" else " – ${exam.end.takeLast(5)}"
                                )
                                Text(
                                    listOfNotNull(
                                            exam.room.ifBlank { "考场待定" },
                                            exam.seat.takeIf { it.isNotBlank() }?.let { "座位 $it" },
                                            if (exam.minutes < 0) null else "提前 ${exam.minutes} 分钟",
                                        )
                                        .joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
                Service.GRADES -> {
                    if (grades.isEmpty()) item { Hint("暂无成绩", "登录后打开个人成绩查询，点击同步成绩。") }
                    else {
                        item {
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                terms.forEach { t ->
                                    FilterChip(t == current, { term = t }, { Text(t) })
                                }
                            }
                            val mean = selected.mapNotNull { it.score.toDoubleOrNull() }.average()
                            Hint(
                                "${selected.size} 门课 · 已获 ${selected.earned().pretty()} 学分",
                                if (mean.isNaN()) "本学期没有数值成绩" else "数值成绩平均分 ${mean.pretty()}",
                            )
                        }
                        items(selected) { g ->
                            ListItem(
                                headlineContent = { Text(g.subject) },
                                supportingContent = {
                                    Text(
                                        listOfNotNull(
                                                g.credits?.let { "${it.pretty()} 学分" },
                                                g.point
                                                    .takeIf { it.isNotEmpty() }
                                                    ?.let { "绩点 $it" },
                                                g.type,
                                            )
                                            .filter(String::isNotBlank)
                                            .joinToString(" · ")
                                    )
                                },
                                trailingContent = {
                                    Text(
                                        g.score,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = if (g.passed()) colors.primary else colors.error,
                                    )
                                },
                            )
                        }
                    }
                }
                Service.CREDITS -> {
                    item {
                        Hint(
                            if (grades.isEmpty()) "尚未同步成绩" else "已获 ${earned.pretty()} 学分",
                            "按已同步的通过成绩统计，同一课程代码只计一次。毕业认定以教务系统为准。",
                        )
                        ScheduleButton(style = MochiButtonStyle.Text, onClick = { portal(Service.GRADES, false) }) { Text("刷新各学期成绩") }
                    }
                    if (targets.isEmpty()) item { Text("尚未读取培养方案，毕业要求与剩余学分暂不可用。") }
                    items(targets) { t ->
                        val value = t.progress(grades)
                        Hint(
                            t.label,
                            if (value == null) "要求 ${t.required.pretty()} 学分 · 已修情况待确认"
                            else
                                "已修 ${value.pretty()} / ${t.required.pretty()} · 还差 ${(t.required-value).coerceAtLeast(0.0).pretty()} 学分",
                        )
                        if (value != null)
                            LinearProgressIndicator(
                                progress = { (value / t.required).toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                    }
                }
                Service.UPDATE -> {
                    item {
                        Hint("最近一次更新", model.lastUpdate)
                        Text("自动检查频率", Modifier.padding(top = 20.dp), fontWeight = FontWeight.Bold)
                        Text(
                            "回到应用时检查。首次同步须确认，手动课程会保留，冲突时由你决定。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (model.bookmark(service) == null)
                            Text("请先从正方个人课表页完成同步，识别到查询入口后才能自动检查。", color = colors.primary)
                    }
                    items(listOf(0, 6, 12, 24, 72, 168)) { hours ->
                        Row(
                            Modifier.fillMaxWidth().clickable { model.setFrequency(hours) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(model.interval == hours, { model.setFrequency(hours) })
                            Text(
                                when {
                                    hours == 0 -> "仅手动"
                                    hours < 24 -> "每 $hours 小时"
                                    else -> "每 ${hours/24} 天"
                                }
                            )
                        }
                    }
                }
            }
        }
        editor?.let { exam ->
            ExamEditor(exam, exams.any { it.key == exam.key }, { editor = null }) {
                model.edit(it)
                editor = null
            }
        }
    }
}

@Composable
private fun Hint(title: String, detail: String) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MochiRoundedRectangle(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, fontWeight = FontWeight.Bold)
            Text(detail, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
