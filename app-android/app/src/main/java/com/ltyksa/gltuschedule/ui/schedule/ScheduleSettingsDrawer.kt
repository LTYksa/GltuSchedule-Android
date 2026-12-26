// GLTU 课表 App —— 课表设置侧边栏
package com.ltyksa.gltuschedule.ui.schedule

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ltyksa.gltuschedule.ui.common.SettingsGroup
import com.ltyksa.gltuschedule.ui.common.SettingsHeading
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ltyksa.gltuschedule.data.GltuTimeTable
import com.ltyksa.gltuschedule.data.MakeupRule
import com.ltyksa.gltuschedule.data.SchedulePreferences
import com.ltyksa.gltuschedule.data.weekdayLabel
import com.ltyksa.gltuschedule.ui.common.GlassDialog
import com.ltyksa.gltuschedule.ui.common.ScheduleButton
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSwitch

internal enum class ScheduleGroup { TERM, DISPLAY, MAKEUP }

@Composable
fun ScheduleSettingsDrawer(
    viewModel: ScheduleViewModel,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ModalDrawerSheet(modifier = modifier, drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            MochiIconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "关闭侧边栏")
            }
            Spacer(Modifier.width(8.dp))
            Text("课表设置", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ScheduleOptions(viewModel)
        }
    }
}

// 侧栏显示全部分组，设置详情仅显示当前分组。两处共用同一套编辑弹窗。
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScheduleOptions(viewModel: ScheduleViewModel, group: ScheduleGroup? = null) {
    val semester by viewModel.semesterName.collectAsStateWithLifecycle()
    val semesterLabel = semester.ifBlank { "未设置学期" }
    val currentWeek by viewModel.currentWeek.collectAsStateWithLifecycle()
    val startDate by viewModel.startDateRaw.collectAsStateWithLifecycle()
    val maxPeriods by viewModel.maxPeriods.collectAsStateWithLifecycle()
    val weekStart by viewModel.weekStart.collectAsStateWithLifecycle()
    val showAllWeeks by viewModel.showAllWeeks.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val hasBackground by viewModel.hasBackground.collectAsStateWithLifecycle()
    val makeupRules by viewModel.makeupRuleList.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<String?>(null) }

    if (group == null || group == ScheduleGroup.TERM) {
        if (group == null) SettingsHeading("学期与周次")
        SettingsGroup {
            DrawerItem("学期", semesterLabel) { dialog = "semester" }
            DrawerItem("开学日期", "${startDate.year}/${startDate.monthValue}/${startDate.dayOfMonth}") { dialog = "term_start" }
            DrawerItem("当前周次", "第 $currentWeek 周") { dialog = "current_week" }
        }
    }
    if (group == null || group == ScheduleGroup.DISPLAY) {
        if (group == null) SettingsHeading("课表外观")
        SettingsGroup {
            DrawerItem("主题与壁纸", themeLabel(themeMode)) { dialog = "theme" }
            DrawerItem("课表显示节数", "前 $maxPeriods 节") { dialog = "periods" }
            DrawerItem("每周起始日", if (weekStart == 7) "周日" else "周一") { dialog = "week_start" }
            SwitchItem("显示非本周课程", showAllWeeks, viewModel::setShowAllWeeks)
            DrawerItem("添加桌面小部件") { dialog = "widget" }
        }
    }
    if (group == null || group == ScheduleGroup.MAKEUP) {
        if (group == null) SettingsHeading("假期与调休")
        SettingsGroup {
            DrawerItem("调休补课", if (makeupRules.isEmpty()) "未识别到调休日" else "${makeupRules.size} 天") {
                dialog = "makeup"
            }
        }
    }

    // ---------------- 弹窗 ----------------

    when (dialog) {
        "semester" -> {
            var input by remember { mutableStateOf(semester) }
            GlassDialog(
                onDismissRequest = { dialog = null },
                title = { Text("设置学期") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "导入课表时会自动识别学期；识别不到就在这里手动填。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            label = { Text("如：2026-2027 第1学期") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    ScheduleButton(style = MochiButtonStyle.Text, onClick = {
                        viewModel.setSemesterName(input)
                        dialog = null
                    }) { Text("保存") }
                },
                dismissButton = { ScheduleButton(style = MochiButtonStyle.Text, onClick = { dialog = null }) { Text("取消") } },
            )
        }

        "term_start" -> {
            // 显示用户选的原始日期；后台会自动推算出该日期所在周的周一
            val initial = startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            val state = rememberDatePickerState(initialSelectedDateMillis = initial)
            DatePickerDialog(
                onDismissRequest = { dialog = null },
                confirmButton = {
                    ScheduleButton(style = MochiButtonStyle.Text, onClick = {
                        state.selectedDateMillis?.let { ms ->
                            val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                            viewModel.setStartDate(picked)
                        }
                        dialog = null
                    }) { Text("确定") }
                },
                dismissButton = { ScheduleButton(style = MochiButtonStyle.Text, onClick = { dialog = null }) { Text("取消") } },
            ) {
                DatePicker(state = state)
            }
        }

        "periods" -> ChoiceDialog(
            title = "课表显示节数",
            options = listOf(6, 8, 10, 12, GltuTimeTable.slots.size).distinct().map { it to "前 $it 节" },
            selected = maxPeriods,
            onPick = { viewModel.setMaxPeriods(it); dialog = null },
            onDismiss = { dialog = null },
        )

        "week_start" -> ChoiceDialog(
            title = "每周起始日",
            options = listOf(1 to "周一", 7 to "周日"),
            selected = weekStart,
            onPick = { viewModel.setWeekStart(it); dialog = null },
            onDismiss = { dialog = null },
        )

        // 节假日屏蔽已移到「设置」标签页（设置 → 节假日屏蔽课程），侧边栏不再重复

        "current_week" -> CurrentWeekDialog(
            current = currentWeek,
            onPick = { viewModel.setCurrentWeek(it); dialog = null },
            onDismiss = { dialog = null },
        )

        "makeup" -> MakeupDialog(
            rules = makeupRules,
            onPick = { date, wd -> viewModel.setMakeupOverride(date, wd) },
            onReset = { date -> viewModel.clearMakeupOverride(date) },
            onDismiss = { dialog = null },
        )

        "theme" -> ThemeDialog(
            themeMode = themeMode,
            hasBackground = hasBackground,
            onThemeModeChange = viewModel::setThemeMode,
            onSaveBackgroundBitmap = viewModel::setBackgroundBitmap,
            onClearBackground = viewModel::clearBackground,
            onDismiss = { dialog = null },
        )
        "widget" -> GlassDialog(
            onDismissRequest = { dialog = null },
            title = { Text("添加桌面小部件") },
            text = {
                Text(
                    "1. 长按桌面空白处\n" +
                        "2. 选择「小部件 / 添加工具」\n" +
                        "3. 搜索「GLTU 课表」\n" +
                        "4. 选规格（2×2 / 4×2 / 4×4）拖到桌面\n\n" +
                        "小米手机：若小部件不刷新，请到\n设置 → 应用管理 → GLTU课表 → 省电策略 → 无限制",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = { ScheduleButton(style = MochiButtonStyle.Text, onClick = { dialog = null }) { Text("知道了") } },
        )
    }
}

/**
 * 「设置当前周次」。
 *
 * 用户通常不知道"开学日期"，但一定知道"这周是第几周"。
 * 交互与「教务系统导入」成功后的那次输入保持一致：**直接填周数**，不弹列表让用户翻。
 * 选好之后由 ViewModel 用「本周周一 − (N−1) 周」反推开学日期。
 */
@Composable
private fun CurrentWeekDialog(
    current: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf(current.toString()) }
    GlassDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置当前周次") },
        text = {
            Column {
                Text(
                    "用来校准「这周是第几周」。填完之后，课表周次和开学日期都会跟着调整。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { v ->
                        // 只留数字，最多两位（与导入页的输入规则一致）
                        val digits = v.filter { it.isDigit() }.take(2)
                        input = digits
                    },
                    label = { Text("当前第几周") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            ScheduleButton(style = MochiButtonStyle.Text, onClick = {
                onPick(input.toIntOrNull()?.coerceIn(1, 30) ?: current)
            }) { Text("确定") }
        },
        dismissButton = { ScheduleButton(style = MochiButtonStyle.Text, onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 「调休补课」：列出放假期间要补课的调休上班日，让用户自己指定补周几的课。
 *
 * 为什么必须能手动改：放假通知只说「X月X日（星期六）上班」，
 * 不会说补周几 —— 那是学校另行通知的，App 只能按惯例猜。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MakeupDialog(
    rules: List<MakeupRule>,
    onPick: (LocalDate, DayOfWeek) -> Unit,
    onReset: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    GlassDialog(
        onDismissRequest = onDismiss,
        title = { Text("调休补课") },
        text = {
            Column(
                modifier = Modifier
                    .height(380.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "放假的调休上班日要补某一天的课（如「10月11日（周六）补10月8日（周三）的课」）。" +
                        "通知里不写补周几，App 按惯例猜一个；猜得不对，点下面的星期自己选。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (rules.isEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "当前没有识别到调休日。放假安排公布后会自动出现；" +
                            "也可以先在「节假日屏蔽」里同步一次数据。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    return@Column
                }

                rules.forEach { rule ->
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(10.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${rule.date.monthValue}月${rule.date.dayOfMonth}日" +
                                "（${weekdayLabel(rule.date.dayOfWeek)}）",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            if (rule.manual) "手动" else "自动",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (rule.manual) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        "现在补 ${rule.sourceDate.monthValue}/${rule.sourceDate.dayOfMonth}" +
                            "（${weekdayLabel(rule.sourceWeekday)}）的课",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 2.dp),
                    )

                    FlowRow(
                        modifier = Modifier.padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        DayOfWeek.entries.forEach { wd ->
                            FilterChip(
                                selected = rule.sourceWeekday == wd,
                                onClick = { onPick(rule.date, wd) },
                                label = { Text(weekdayLabel(wd)) },
                            )
                        }
                        if (rule.manual) {
                            ScheduleButton(style = MochiButtonStyle.Text, onClick = { onReset(rule.date) }) { Text("恢复自动") }
                        }
                    }
                }
            }
        },
        confirmButton = { ScheduleButton(style = MochiButtonStyle.Text, onClick = onDismiss) { Text("完成") } },
    )
}

/** 个性换肤：主题模式 + 课表背景图（选图后会进入裁切界面）。 */
@Composable
private fun ThemeDialog(
    themeMode: Int,
    hasBackground: Boolean,
    onThemeModeChange: (Int) -> Unit,
    onSaveBackgroundBitmap: (android.graphics.Bitmap) -> Boolean,
    onClearBackground: () -> Unit,
    onDismiss: () -> Unit,
) {
    var message by remember { mutableStateOf<String?>(null) }
    var pendingCrop by remember { mutableStateOf<Uri?>(null) }

    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) pendingCrop = uri else message = "未选择图片"
    }

    // 选完图先进裁切界面（整屏所见即所得）
    pendingCrop?.let { uri ->
        BackgroundCropScreen(
            uri = uri,
            onCancel = { pendingCrop = null },
            onConfirm = { bitmap ->
                val ok = onSaveBackgroundBitmap(bitmap)
                message = if (ok) "壁纸已设置，已铺满背景" else "壁纸保存失败，请换一张试试"
                pendingCrop = null
            },
        )
        return
    }

    GlassDialog(
        onDismissRequest = onDismiss,
        title = { Text("主题与壁纸") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("主题", style = MaterialTheme.typography.labelLarge)
                listOf(
                    SchedulePreferences.THEME_SYSTEM to "跟随系统",
                    SchedulePreferences.THEME_LIGHT to "浅色",
                    SchedulePreferences.THEME_DARK to "深色",
                ).forEach { (v, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onThemeModeChange(v) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = themeMode == v, onClick = { onThemeModeChange(v) })
                        Text(label, style = MaterialTheme.typography.bodyMedium)
                    }
                }

                Spacer(Modifier.height(8.dp))
                Text("课表壁纸", style = MaterialTheme.typography.labelLarge)
                Text(
                    if (hasBackground) "当前：已设置自定义壁纸" else "当前：默认背景",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScheduleButton(style = MochiButtonStyle.Text, onClick = {
                        pickImage.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    }) { Text(if (hasBackground) "更换壁纸" else "选择壁纸") }
                    if (hasBackground) {
                        ScheduleButton(style = MochiButtonStyle.Text, onClick = {
                            onClearBackground()
                            message = "已移除壁纸"
                        }) { Text("移除壁纸") }
                    }
                }
                Text(
                    "选好后进入裁切：双指缩放、拖动，自动铺满屏幕",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                message?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = { ScheduleButton(style = MochiButtonStyle.Text, onClick = onDismiss) { Text("完成") } },
    )
}

private fun themeLabel(mode: Int): String = when (mode) {
    SchedulePreferences.THEME_LIGHT -> "浅色"
    SchedulePreferences.THEME_DARK -> "深色"
    else -> "跟随系统"
}

// ---------------- 列表项 ----------------

@Composable
private fun DrawerItem(title: String, value: String? = null, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 8.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (value != null) {
            Text(
                text = value,
                modifier = Modifier.widthIn(max = 154.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun SwitchItem(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        MochiSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ChoiceDialog(
    title: String,
    options: List<Pair<Int, String>>,
    selected: Int,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    GlassDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(value) }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == selected, onClick = { onPick(value) })
                        Text(label)
                    }
                }
            }
        },
        confirmButton = { ScheduleButton(style = MochiButtonStyle.Text, onClick = onDismiss) { Text("取消") } },
    )
}
