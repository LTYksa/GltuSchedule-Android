package com.ltyksa.gltuschedule.ui.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ltyksa.gltuschedule.model.Course

internal data class ExamSelection(val item: ScheduledExam, val conflicts: List<Course>)

@Composable
internal fun ExamGridCard(selection: ExamSelection, modifier: Modifier, onClick: () -> Unit) {
    val item = selection.item
    val colors = MaterialTheme.colorScheme
    val hint = if (selection.conflicts.isEmpty()) "考试" else "考·课"
    BoxWithConstraints(
        modifier.padding(1.dp).clip(RoundedCornerShape(6.dp))
            .background(colors.errorContainer)
            .semantics {
                contentDescription = "考试，${item.exam.subject}，${item.timeLabel}" +
                    if (selection.conflicts.isEmpty()) "" else "，有课程冲突，点击查看"
            }
            .clickable(onClick = onClick),
    ) {
        val lines = with(androidx.compose.ui.platform.LocalDensity.current) { (maxHeight / 12.sp.toDp()).toInt() }
        Column(Modifier.fillMaxSize().padding(horizontal = 2.dp)) {
            Text(hint, fontWeight = FontWeight.Bold, color = colors.error, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1)
            Text(item.exam.subject, color = colors.onErrorContainer, fontSize = 10.sp, lineHeight = 12.sp,
                maxLines = (lines - 3).coerceIn(1, 4), overflow = TextOverflow.Ellipsis)
            Text(item.startLabel, color = colors.onErrorContainer, fontSize = 9.sp, lineHeight = 12.sp, maxLines = 1)
            Text(item.endLabel ?: "开考", color = colors.onErrorContainer, fontSize = 9.sp, lineHeight = 12.sp, maxLines = 1)
            if (lines >= 8 && item.exam.room.isNotBlank()) {
                Text(item.exam.room, color = colors.onErrorContainer, fontSize = 9.sp, lineHeight = 12.sp,
                    maxLines = lines - 7, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun ExamDayCard(item: ScheduledExam, onClick: () -> Unit) {
    Surface(
        onClick = onClick, color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("考试 · ${item.exam.subject}", fontWeight = FontWeight.Bold)
            Text(listOf(item.timeLabel, item.exam.room).filter(String::isNotBlank).joinToString("  ·  "))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExamDetails(
    selection: ExamSelection,
    onDismiss: () -> Unit,
    onCourse: (Course) -> Unit,
    onExams: () -> Unit,
) {
    val item = selection.item
    val exam = item.exam
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("考试 · ${exam.subject}", style = MaterialTheme.typography.titleLarge)
            Text("${item.date}   ${item.timeLabel}")
            if (exam.room.isNotBlank()) Text("考场  ${exam.room}")
            if (exam.seat.isNotBlank()) Text("座位号  ${exam.seat}")
            if (selection.conflicts.isNotEmpty()) {
                HorizontalDivider()
                Text("同时段课程", style = MaterialTheme.typography.titleSmall)
                selection.conflicts.forEach { course ->
                    TextButton(onClick = { onCourse(course) }) { Text(course.name) }
                }
            }
            TextButton(onClick = onExams) { Text("查看全部考试") }
        }
    }
}
