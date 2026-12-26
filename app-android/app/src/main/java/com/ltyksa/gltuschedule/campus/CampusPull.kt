package com.ltyksa.gltuschedule.campus

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import ui.feice.mochi.shape.MochiRoundedRectangle
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.EventNote
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusPull(open: () -> Unit, content: @Composable () -> Unit) {
    val pull = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = false,
        onRefresh = open,
        state = pull,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            val fraction = pull.distanceFraction
            if (fraction > 0f) {
                Surface(
                    Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
                    shape = MochiRoundedRectangle(28.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.ArrowDownward,
                            null,
                            Modifier.size(17.dp).rotate(180f * fraction.coerceAtMost(1f)),
                        )
                        Text(
                            if (fraction >= 1f) " 松开进入校园生活" else " 下拉进入校园生活",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        },
    ) {
        Box(Modifier.fillMaxSize().offset { IntOffset(0, (64.dp * pull.distanceFraction).roundToPx()) }) { content() }
    }
}

@Composable
fun ExamStrip(exams: List<Exam>, dates: List<LocalDate>, open: () -> Unit) {
    val visible = exams.filter { LocalDate.parse(it.start.take(10)) in dates }
    if (visible.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        visible.forEach { e ->
            AssistChip(
                onClick = open,
                label = { Text("考试 · " + e.label()) },
                leadingIcon = {
                    Icon(Icons.AutoMirrored.Filled.EventNote, null, Modifier.size(17.dp))
                },
            )
        }
    }
}
