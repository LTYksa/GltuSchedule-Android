package com.ltyksa.gltuschedule.campus

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ltyksa.gltuschedule.data.SemesterStore
import com.ltyksa.gltuschedule.model.Course
import com.ltyksa.gltuschedule.ui.common.ScheduleButton
import java.time.LocalDateTime
import ui.feice.mochi.basic.MochiButtonStyle

@Composable
fun ExamEditor(e: Exam, existing: Boolean, close: () -> Unit, save: (Exam) -> Unit) {
    var subject by remember { mutableStateOf(e.subject) }
    var day by remember { mutableStateOf(e.start.take(10)) }
    var from by remember { mutableStateOf(e.start.takeLast(5)) }
    var to by remember { mutableStateOf(e.end.takeLast(5)) }
    var room by remember { mutableStateOf(e.room) }
    var seat by remember { mutableStateOf(e.seat) }
    var minutes by remember { mutableIntStateOf(e.minutes) }
    var deleting by remember { mutableStateOf(false) }
    val start = runCatching { LocalDateTime.parse(day + "T" + from) }.getOrNull()
    val end = runCatching { LocalDateTime.parse(day + "T" + to) }.getOrNull()
    val valid =
        subject.isNotBlank() &&
            start != null &&
            from.length == 5 &&
            (to.isBlank() || to.length == 5 && end != null && end > start)
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(16.dp),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(20.dp).imePadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(if (existing) "编辑考试" else "添加考试", style = MaterialTheme.typography.titleLarge)
                Column(
                    Modifier.fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        subject,
                        { subject = it },
                        Modifier.fillMaxWidth(),
                        label = { Text("科目") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        day,
                        { day = it },
                        Modifier.fillMaxWidth(),
                        label = { Text("日期 YYYY-MM-DD") },
                        singleLine = true,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            from,
                            { from = it },
                            Modifier.weight(1f),
                            label = { Text("开始 HH:mm") },
                            singleLine = true,
                        )
                        OutlinedTextField(
                            to,
                            { to = it },
                            Modifier.weight(1f),
                            label = { Text("结束 HH:mm") },
                            singleLine = true,
                        )
                    }
                    if (!valid && subject.isNotBlank())
                        Text("请检查日期和时间，结束时间须晚于开始时间。", color = MaterialTheme.colorScheme.error)
                    OutlinedTextField(
                        room,
                        { room = it },
                        Modifier.fillMaxWidth(),
                        label = { Text("考场") },
                        singleLine = true,
                    )
                    OutlinedTextField(
                        seat,
                        { seat = it },
                        Modifier.fillMaxWidth(),
                        label = { Text("座位号") },
                        singleLine = true,
                    )
                    Text("考试提醒", fontWeight = FontWeight.Bold)
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        listOf(-1, 0, 15, 30, 60).forEach { m ->
                            FilterChip(
                                minutes == m,
                                { minutes = m },
                                {
                                    Text(
                                        when (m) {
                                            -1 -> "关闭"
                                            0 -> "开始时"
                                            else -> "提前 $m 分钟"
                                        }
                                    )
                                },
                            )
                        }
                    }
                    if (existing)
                        ScheduleButton(style = MochiButtonStyle.Text,
                            onClick = {
                                if (deleting) save(e.copy(hidden = true)) else deleting = true
                            }
                        ) {
                            Text(
                                if (deleting) "确认删除考试" else "删除考试",
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    ScheduleButton(style = MochiButtonStyle.Text, onClick = close) { Text("取消") }
                    ScheduleButton(
                        enabled = valid,
                        onClick = {
                            save(
                                e.copy(
                                    subject = subject.trim(),
                                    start = start.toString(),
                                    end = end?.toString().orEmpty(),
                                    room = room.trim(),
                                    seat = seat.trim(),
                                    minutes = minutes,
                                )
                            )
                        },
                    ) {
                        Text("保存")
                    }
                }
            }
        }
    }
}
private fun Course.summary() =
    "周${"一二三四五六日"[dayOfWeek.value-1]} $startIndex–$endIndex 节 · $location · $teacher · $displayWeeks"

@Composable
fun MergeDialog(model: CampusModel, done: () -> Unit) {
    val request = model.review ?: return
    val context = LocalContext.current
    val plan = request.plan
    val school = remember(request) { mutableStateMapOf<Int, Boolean>() }
    var week by
        remember(request) {
            mutableStateOf((request.result.week ?: SemesterStore.currentWeek(context)).toString())
        }
    fun dismiss() {
        model.cancelReview()
    }
    Dialog(
        onDismissRequest = ::dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(16.dp),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("确认课表更新", style = MaterialTheme.typography.titleLarge)
                Text(request.result.term.ifBlank { "未识别学期，请核对当前课表" })
                if (
                    request.result.term != SemesterStore.semesterName(context) &&
                        SemesterStore.semesterName(context).isNotBlank()
                )
                    Text("学期不同，请核对后再合并", color = MaterialTheme.colorScheme.error)
                OutlinedTextField(
                    week,
                    { week = it.filter(Char::isDigit).take(2) },
                    label = { Text("当前周次（1–30）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (plan.changes.isEmpty()) Text("课程无变化")
                    plan.changes.forEachIndexed { index, change ->
                        HorizontalDivider()
                        Text("${change.kind} · ${change.title}", fontWeight = FontWeight.Bold)
                        Text(
                            "本地  " + (change.local?.summary() ?: "无"),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "教务  " + (change.remote?.summary() ?: "无"),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (change.conflict) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(school[index] ?: false, { school[index] = it })
                                Text(if (change.remote == null) "移除本地课程" else "采用教务版本")
                            }
                            Text("不勾选则保留本地版本", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (plan.preserved.isNotEmpty()) {
                        HorizontalDivider()
                        Text("保留原有课程 · ${plan.preserved.size} 条", fontWeight = FontWeight.Bold)
                        Text(
                            plan.preserved.joinToString("、") { it.name },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    ScheduleButton(style = MochiButtonStyle.Text, onClick = ::dismiss, enabled = !model.busy) { Text("取消") }
                    ScheduleButton(
                        enabled = !model.busy && (week.toIntOrNull() ?: 0) in 1..30,
                        onClick = {
                            model.confirm(school.filterValues { it }.keys, week.toInt(), done)
                        },
                    ) {
                        Text("确认合并")
                    }
                }
            }
        }
    }
}
