// GLTU 课表 App —— 设置页（获取课表 + 节假日屏蔽与同步 + 上课提醒时间 + 同步日历）
package com.ltyksa.gltuschedule.ui.settings

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import com.ltyksa.gltuschedule.ui.navigation.LocalTabPadding
import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import ui.feice.mochi.shape.MochiRoundedRectangle
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.LaunchedEffect
import com.ltyksa.gltuschedule.notification.ReminderPreference
import com.ltyksa.gltuschedule.ui.common.SettingsGroup
import com.ltyksa.gltuschedule.ui.common.SettingsHeading
import com.ltyksa.gltuschedule.ui.schedule.ScheduleOptions
import com.ltyksa.gltuschedule.ui.schedule.ScheduleGroup
import com.ltyksa.gltuschedule.ui.schedule.ScheduleViewModel
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ltyksa.gltuschedule.AppInfo
import com.ltyksa.gltuschedule.data.HolidayType
import com.ltyksa.gltuschedule.ui.common.ScheduleButton
import com.ltyksa.gltuschedule.ui.common.SettingSwitchRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiBrowserSheet
import ui.feice.mochi.basic.rememberMochiBrowserState

internal enum class SettingsPage(val title: String, val icon: ImageVector) {
    COURSES("课程管理", Icons.AutoMirrored.Outlined.MenuBook),
    TERM("学期与周次", Icons.Outlined.DateRange),
    DISPLAY("课表外观", Icons.Outlined.Palette),
    HOLIDAYS("假期与调休", Icons.Outlined.BeachAccess),
    REMINDER("课程提醒", Icons.Outlined.Notifications),
    CALENDAR("日历同步", Icons.Outlined.EventRepeat),
    ABOUT("关于", Icons.Outlined.Info);

    val route get() = "settings/$name"
}

@Composable
internal fun SettingsScreen(schedule: ScheduleViewModel, open: (SettingsPage) -> Unit) {
    val context = LocalContext.current
    val week by schedule.currentWeek.collectAsStateWithLifecycle()
    var reminders by remember { mutableStateOf(ReminderPreference.settings(context).enabled) }
    LifecycleResumeEffect(schedule) {
        schedule.refreshSemesterInfo()
        reminders = ReminderPreference.settings(context).enabled
        onPauseOrDispose { }
    }
    Column(
        Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .verticalScroll(rememberScrollState())
            .padding(bottom = LocalTabPadding.current.calculateBottomPadding())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("设置", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        SettingsHeading("课表")
        SettingsGroup {
            PageRow(SettingsPage.COURSES, open)
            PageRow(SettingsPage.TERM, open, "第 $week 周")
            PageRow(SettingsPage.DISPLAY, open)
            PageRow(SettingsPage.HOLIDAYS, open)
        }
        SettingsHeading("提醒与同步")
        SettingsGroup {
            PageRow(SettingsPage.REMINDER, open, if (reminders) "已开启" else "已关闭")
            PageRow(SettingsPage.CALENDAR, open)
        }
        SettingsHeading("其他")
        SettingsGroup { PageRow(SettingsPage.ABOUT, open, "v${AppInfo.version(context)}") }
    }
}

@Composable
private fun PageRow(page: SettingsPage, open: (SettingsPage) -> Unit, summary: String? = null) {
    Row(
        Modifier.fillMaxWidth().clickable { open(page) }.padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(shape = MochiRoundedRectangle(11.dp), color = MaterialTheme.colorScheme.primaryContainer) {
            Icon(page.icon, null, Modifier.padding(7.dp).size(19.dp))
        }
        Text(page.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        summary?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
    }
}

@Composable
internal fun SettingsDetail(
    page: SettingsPage,
    schedule: ScheduleViewModel,
    onNavigateToWebImport: () -> Unit,
    onNavigateToShare: () -> Unit,
    onAddCourse: () -> Unit,
    onNavigateToAppearance: () -> Unit,
) {
    if (page == SettingsPage.ABOUT) {
        val browser = rememberMochiBrowserState()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            AboutSettings { browser.open(AppInfo.GITHUB_URL) }
        }
        MochiBrowserSheet(browser)
        return
    }
    if (page == SettingsPage.REMINDER) {
        CourseReminderScreen(onNavigateToAppearance = onNavigateToAppearance)
        return
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (page) {
            SettingsPage.TERM -> ScheduleOptions(schedule, ScheduleGroup.TERM)
            SettingsPage.DISPLAY -> ScheduleOptions(schedule, ScheduleGroup.DISPLAY)
            SettingsPage.REMINDER -> Unit
            SettingsPage.COURSES -> SettingsGroup {
                SettingsAction("教务系统导入", "登录后预览并合并课表", onNavigateToWebImport)
                HorizontalDivider(Modifier.padding(horizontal = 18.dp))
                SettingsAction("课表分享码", "导出课表或导入同学的分享码", onNavigateToShare)
                HorizontalDivider(Modifier.padding(horizontal = 18.dp))
                SettingsAction("手动添加课程", "填写课程、地点和上课时间", onAddCourse)
            }

            SettingsPage.HOLIDAYS -> HolidaySettings(schedule)
            SettingsPage.CALENDAR -> CalendarSettings()
            SettingsPage.ABOUT -> Unit
        }
    }
}

@Composable
private fun HolidaySettings(schedule: ScheduleViewModel, viewModel: SettingsViewModel = viewModel()) {
    val blockSettings by viewModel.blockSettings.collectAsStateWithLifecycle()
    val syncing by viewModel.syncing.collectAsStateWithLifecycle()
    val syncMessage by viewModel.syncMessage.collectAsStateWithLifecycle()
    val lastSyncAt by viewModel.lastSyncAt.collectAsStateWithLifecycle()
    val holidayCount by viewModel.holidayCount.collectAsStateWithLifecycle()
    val holidayList by viewModel.holidayList.collectAsStateWithLifecycle()
    val syncSource by viewModel.syncSource.collectAsStateWithLifecycle()
    var showHolidayList by remember { mutableStateOf(false) }

    LaunchedEffect(lastSyncAt) { schedule.refreshSemesterInfo() }
    ScheduleOptions(schedule, ScheduleGroup.MAKEUP)
    SettingsGroup {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("节假日屏蔽课程", style = MaterialTheme.typography.titleMedium)
            Text(
                "中国大陆法定假期和学校校历 · 已收录 $holidayCount 条",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // 三个互相独立的屏蔽开关
            Column {
                SettingSwitchRow(
                    title = "屏蔽法定节假日",
                    subtitle = "元旦 / 春节 / 清明节 / 劳动节 / 端午节 / 中秋节 / 国庆节",
                    checked = blockSettings.statutory,
                    onCheckedChange = {
                        viewModel.setBlockSettings(blockSettings.copy(statutory = it))
                    },
                )
                SettingSwitchRow(
                    title = "屏蔽学校假期",
                    subtitle = "校运会 / 寒假 / 暑假（来自 GLTU 校历）",
                    checked = blockSettings.school,
                    onCheckedChange = {
                        viewModel.setBlockSettings(blockSettings.copy(school = it))
                    },
                )
                SettingSwitchRow(
                    title = "屏蔽日常周末",
                    subtitle = "周六、周日",
                    checked = blockSettings.weekend,
                    onCheckedChange = {
                        viewModel.setBlockSettings(blockSettings.copy(weekend = it))
                    },
                )
                Text(
                    "补班日（调休上班的周末）不受以上开关影响，一律照常上课；" +
                        "三个开关互相独立，可任意组合。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text(
                "启动应用及每日凌晨自动检查更新 · " + syncSource.ifBlank { "内置数据" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScheduleButton(style = MochiButtonStyle.Text, onClick = { viewModel.syncHolidays() }, enabled = !syncing) {
                    if (syncing) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Text("同步中…")
                    } else {
                        Text("同步节假日")
                    }
                }
                Text(
                    if (lastSyncAt > 0) {
                        "上次同步：" + SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)
                            .format(Date(lastSyncAt))
                    } else {
                        "尚未同步（使用内置数据）"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            syncMessage?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            // 已收录假期清单（用户可自行核对是不是中国大陆的节日）
            ScheduleButton(style = MochiButtonStyle.Text, onClick = { showHolidayList = !showHolidayList }) {
                Text(if (showHolidayList) "收起假期清单" else "查看已收录的假期清单（${holidayList.size} 条）")
            }
            if (showHolidayList) {
                val groups = listOf(
                    HolidayType.STATUTORY to "法定节假日（中国大陆）",
                    HolidayType.SCHOOL to "学校假期（GLTU 校历）",
                    HolidayType.MAKEUP to "调休补班日",
                    HolidayType.USER_DEFINED to "自定义假期",
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    groups.forEach { (type, groupLabel) ->
                        val items = holidayList.filter { it.type == type }
                        if (items.isEmpty()) return@forEach

                        Text(
                            "$groupLabel · ${items.size} 条",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                        )
                        items.forEach { h ->
                            // 当前开关下这天会不会被屏蔽
                            val willBlock = when (type) {
                                HolidayType.STATUTORY, HolidayType.USER_DEFINED -> blockSettings.statutory
                                HolidayType.SCHOOL -> blockSettings.school
                                HolidayType.MAKEUP -> false
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    h.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.width(96.dp),
                                )
                                Text(
                                    text = if (h.start == h.end) {
                                        "${h.start.monthValue}月${h.start.dayOfMonth}日"
                                    } else {
                                        "${h.start.monthValue}/${h.start.dayOfMonth} – " +
                                            "${h.end.monthValue}/${h.end.dayOfMonth}"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = if (type == HolidayType.MAKEUP) "照常上课"
                                    else if (willBlock) "已屏蔽" else "未屏蔽",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        type == HolidayType.MAKEUP ->
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        willBlock -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.outline
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarSettings(viewModel: SettingsViewModel = viewModel()) {
    val syncingCalendar by viewModel.syncingCalendar.collectAsStateWithLifecycle()
    val calendarMessage by viewModel.calendarMessage.collectAsStateWithLifecycle()
    // 日历权限：授予后自动继续同步
    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        if (result.values.all { it }) {
            viewModel.syncToCalendar()
        } else {
            viewModel.setCalendarMessage("未授予日历权限，无法同步")
        }
    }

    SettingsGroup {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("同步到手机日历", style = MaterialTheme.typography.titleMedium)
            Text(
                "把课表一次性写进系统日历，可在日历 App 里查看、也能随账号同步到其他设备。" +
                    "周次连续的课会写成「每周重复」，单双周等不规则周次会逐次写入。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Column {
                ScheduleButton(style = MochiButtonStyle.Text, onClick = {
                    if (viewModel.hasCalendarPermission()) {
                        viewModel.syncToCalendar()
                    } else {
                        calendarPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.READ_CALENDAR,
                                Manifest.permission.WRITE_CALENDAR,
                            ),
                        )
                    }
                }, enabled = !syncingCalendar) {
                    if (syncingCalendar) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Text("同步中…")
                    } else {
                        Text("一键同步课表到日历")
                    }
                }
                Text(
                    "重复点击会先清理上次同步的条目，不会重复",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            calendarMessage?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun AboutSettings(openRepository: () -> Unit) {
    val context = LocalContext.current
    SettingsGroup {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    AppInfo.NAME,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = MochiRoundedRectangle(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        "v${AppInfo.version(context)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AboutRow("作者", AppInfo.AUTHOR)
            AboutRow("开源", "${AppInfo.OPEN_SOURCE}，欢迎 Star / Issue / PR")
            if (AppInfo.GITHUB_URL.isNotBlank()) {
                ScheduleButton(style = MochiButtonStyle.Text, onClick = openRepository) {
                    Text("查看 GitHub 仓库")
                }
            }
            Text(
                AppInfo.TECH,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 「关于」里的一行信息。 */
@Composable
private fun AboutRow(label: String, value: String) {
    Row {
        Text(
            "$label：",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SettingsAction(label: String, hint: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("›", fontSize = 24.sp, color = MaterialTheme.colorScheme.primary)
    }
}
