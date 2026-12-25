package com.ltyksa.gltuschedule.ui.settings

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ltyksa.gltuschedule.data.GltuTimeTable
import com.ltyksa.gltuschedule.model.Course
import com.ltyksa.gltuschedule.notification.ClassDndController
import com.ltyksa.gltuschedule.notification.ReminderLabelFormatter
import com.ltyksa.gltuschedule.notification.ReminderPreference
import com.ltyksa.gltuschedule.notification.ReminderSettings
import com.ltyksa.gltuschedule.notification.ReminderTestNotification
import com.ltyksa.gltuschedule.notification.ShizukuRingerController
import com.ltyksa.gltuschedule.notification.SuperIslandNotification
import com.ltyksa.gltuschedule.ui.common.NumberWheel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun CourseReminderScreen(
    onNavigateToAppearance: () -> Unit,
    viewModel: CourseReminderViewModel = viewModel(),
) {
    val settings by viewModel.settings.collectAsState()
    val context = LocalContext.current
    val totalSections = GltuTimeTable.slots.size
    val masterEnabled = settings.enabled
    var showPreClassDialog by remember { mutableStateOf(false) }
    var showNextDayDialog by remember { mutableStateOf(false) }
    var showInClassDialog by remember { mutableStateOf(false) }
    var dndMenuExpanded by remember { mutableStateOf(false) }
    var pendingMaster by remember { mutableStateOf<Boolean?>(null) }
    var pendingTest by remember { mutableStateOf(false) }
    var notificationGranted by remember { mutableStateOf(hasNotificationPermission(context)) }
    var exactAlarmAllowed by remember { mutableStateOf(canScheduleExactAlarms(context)) }
    var ignoringBattery by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }
    var dndGranted by remember { mutableStateOf(ClassDndController.hasAccess(context)) }
    var promotedAllowed by remember { mutableStateOf(canPostPromotedNotifications(context)) }
    var shizukuRunning by remember { mutableStateOf(ShizukuRingerController.isRunning()) }
    var shizukuAuthorized by remember { mutableStateOf(ShizukuRingerController.isAuthorized()) }
    val silentModeNeedsShizuku = Build.VERSION.SDK_INT >= 37 && settings.dndEnabled &&
        settings.dndMode == ReminderPreference.DND_SILENT
    val islandShizukuInUse = settings.notificationStyle == ReminderPreference.STYLE_ISLAND &&
        SuperIslandNotification.isSupported(context)
    val shizukuInUse = islandShizukuInUse || silentModeNeedsShizuku
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    val islandStatus by SuperIslandNotification.testStatus.collectAsState()

    fun sendTestNotification() {
        ReminderTestNotification.send(context)
        if (settings.notificationStyle != ReminderPreference.STYLE_ISLAND) {
            Toast.makeText(context, "测试通知已发送", Toast.LENGTH_SHORT).show()
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notificationGranted = granted
        val pending = pendingMaster
        val shouldSendTest = pendingTest
        pendingMaster = null
        pendingTest = false
        if (granted && pending != null) {
            viewModel.setMasterEnabled(pending)
        }
        if (granted && shouldSendTest) {
            sendTestNotification()
        } else if (!granted && (pending != null || shouldSendTest)) {
            val message = if (shouldSendTest) "请允许通知后测试提醒" else "请允许通知后开启课程提醒"
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    fun refreshPermissions() {
        notificationGranted = hasNotificationPermission(context)
        exactAlarmAllowed = canScheduleExactAlarms(context)
        ignoringBattery = isIgnoringBatteryOptimizations(context)
        dndGranted = ClassDndController.hasAccess(context)
        promotedAllowed = canPostPromotedNotifications(context)
        shizukuRunning = ShizukuRingerController.isRunning()
        shizukuAuthorized = ShizukuRingerController.isAuthorized()
        viewModel.refresh()
        viewModel.rescheduleCurrentSettings()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshPermissions()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) { refreshPermissions() }

    Column(modifier = Modifier.fillMaxSize()) {
      Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ReminderCard {
            ReminderSwitchRow(
                title = "开启提醒",
                summary = "管理课前、课中和次日提醒",
                checked = masterEnabled,
                onCheckedChange = { enabled ->
                    if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationGranted) {
                        pendingMaster = true
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        viewModel.setMasterEnabled(enabled)
                    }
                },
            )
        }

        SectionTitle("提醒内容")
        ReminderCard {
            ReminderSwitchRow(
                title = "课前提醒",
                summary = "${settings.preClassMinutes} 分钟 · ${sectionSummary(settings, totalSections)}",
                checked = settings.preClassEnabled,
                enabled = masterEnabled,
                onCheckedChange = { enabled -> viewModel.update { it.copy(preClassEnabled = enabled) } },
                onClick = { showPreClassDialog = true },
            )
            CardDivider()
            ReminderSwitchRow(
                title = "次日课程提醒",
                summary = "明日课程与首节时间 · ${formatTime(settings.nextDayHour, settings.nextDayMinute)}",
                checked = settings.nextDayEnabled,
                enabled = masterEnabled,
                onCheckedChange = { enabled -> viewModel.update { it.copy(nextDayEnabled = enabled) } },
                onClick = { showNextDayDialog = true },
            )
            CardDivider()
            ReminderSwitchRow(
                title = "课中提醒",
                summary = if (settings.inClassTimingMode == ReminderPreference.IN_CLASS_FULL) {
                    "上课中显示课程状态与下课倒计时"
                } else {
                    "下课前 ${settings.inClassLeadMinutes} 分钟显示"
                },
                checked = settings.inClassEnabled,
                enabled = masterEnabled,
                onCheckedChange = { enabled -> viewModel.update { it.copy(inClassEnabled = enabled) } },
                onClick = { showInClassDialog = true },
            )
        }

        ReminderCard {
            PreferenceNavigationRow(
                title = "通知外观",
                value = styleLabel(settings.notificationStyle, SuperIslandNotification.isSupported(context)),
                onClick = onNavigateToAppearance,
            )
        }

        SectionTitle("上课勿扰")
        ReminderCard {
            ReminderSwitchRow(
                title = "自动开启勿扰",
                summary = if (dndGranted) "上课时切换，最后一节下课后恢复" else "需要授予勿扰权限",
                checked = settings.dndEnabled,
                enabled = masterEnabled,
                onCheckedChange = { enabled ->
                    viewModel.update { it.copy(dndEnabled = enabled) }
                    if (enabled && !dndGranted) openDndSettings(context)
                },
            )
            if (settings.dndEnabled && masterEnabled) {
                CardDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { dndMenuExpanded = true }
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("勿扰模式档位", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(dndLabel(settings.dndMode), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(5.dp))
                    Text("⌄", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    DropdownMenu(
                        expanded = dndMenuExpanded,
                        onDismissRequest = { dndMenuExpanded = false },
                    ) {
                        listOf(
                            ReminderPreference.DND_TOTAL to "完全勿扰",
                            ReminderPreference.DND_SILENT to "静音模式",
                            ReminderPreference.DND_PRIORITY to "勿扰模式",
                        ).forEach { (mode, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    dndMenuExpanded = false
                                    viewModel.update { it.copy(dndMode = mode) }
                                    if (mode != ReminderPreference.DND_SILENT && !dndGranted) openDndSettings(context)
                                },
                            )
                        }
                    }
                }
                if (!dndGranted) {
                    TextButton(
                        onClick = { openDndSettings(context) },
                        modifier = Modifier.padding(start = 10.dp, bottom = 4.dp),
                    ) { Text("授予勿扰权限") }
                }
                if (shizukuInUse && !shizukuAuthorized) {
                    TextButton(
                        onClick = {
                            if (!shizukuRunning) {
                                Toast.makeText(context, "请先安装并启动 Shizuku", Toast.LENGTH_SHORT).show()
                            } else {
                                ShizukuRingerController.requestPermission { granted ->
                                    shizukuAuthorized = granted
                                    viewModel.rescheduleCurrentSettings()
                                    if (!granted) Toast.makeText(context, "Shizuku 授权未完成", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        modifier = Modifier.padding(start = 10.dp, bottom = 4.dp),
                    ) { Text(if (shizukuRunning) "授权 Shizuku" else "检查 Shizuku") }
                }
            }
        }

        ReminderCard {
            Text(
                text = if (permissionCount(notificationGranted, exactAlarmAllowed, ignoringBattery, dndGranted, promotedAllowed,
                        shizukuInUse && !shizukuAuthorized) == 0) {
                    "所有提醒权限均已就绪"
                } else {
                    "有 ${permissionCount(notificationGranted, exactAlarmAllowed, ignoringBattery, dndGranted, promotedAllowed,
                        shizukuInUse && !shizukuAuthorized)} 项权限待处理"
                },
                color = if (permissionCount(notificationGranted, exactAlarmAllowed, ignoringBattery, dndGranted, promotedAllowed,
                        shizukuInUse && !shizukuAuthorized) == 0) {
                    MaterialTheme.colorScheme.primary
                } else MaterialTheme.colorScheme.tertiary,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            )
            CardDivider()
            PermissionRow("通知权限", notificationGranted, if (notificationGranted) "已授权" else "未授权") {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PermissionRow("精确闹钟", exactAlarmAllowed, if (exactAlarmAllowed) "已授权" else "未授权") {
                    openExactAlarmSettings(context)
                }
            }
            PermissionRow("电池优化", ignoringBattery, if (ignoringBattery) "已忽略" else "可能限制后台提醒") {
                openBatterySettings(context)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PermissionRow("勿扰权限", dndGranted, if (dndGranted) "已授权" else "未授权") {
                    openDndSettings(context)
                }
            }
            if (Build.VERSION.SDK_INT >= 36) {
                PermissionRow("实时通知", promotedAllowed, if (promotedAllowed) "已授权" else "未授权") {
                    openPromotedSettings(context)
                }
            }
            PermissionRow("自启动", null, "前往检查") { openAppDetails(context) }
            if (shizukuInUse) {
                PermissionRow(
                    title = "Shizuku",
                    good = shizukuAuthorized,
                    status = when {
                        !shizukuRunning -> "未运行"
                        shizukuAuthorized -> "已授权"
                        else -> "未授权"
                    },
                    summary = when {
                        !shizukuRunning -> "先安装并启动 Shizuku，再回到这里授权"
                        !shizukuAuthorized -> "允许 GLTU 课表使用 Shizuku"
                        else -> null
                    },
                ) {
                    if (shizukuRunning) {
                        ShizukuRingerController.requestPermission {
                            shizukuAuthorized = it
                            viewModel.rescheduleCurrentSettings()
                        }
                    } else {
                        ShizukuRingerController.openActivation(context)
                    }
                }
            }
        }
      }
      if (settings.notificationStyle == ReminderPreference.STYLE_ISLAND) {
          islandStatus?.let { message ->
              Text(
                  text = message,
                  style = MaterialTheme.typography.bodySmall,
                  modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
              )
          }
      }
      Button(
          onClick = {
              if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationGranted) {
                  pendingTest = true
                  notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
              } else {
                  sendTestNotification()
              }
          },
          modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 10.dp)
              .height(56.dp),
          shape = RoundedCornerShape(28.dp),
      ) {
          Text(testActionLabel(settings, SuperIslandNotification.isSupported(context)))
      }
    }

    if (showPreClassDialog) {
        PreClassSettingsDialog(
            settings = settings,
            totalSections = totalSections,
            onDismiss = { showPreClassDialog = false },
            onConfirm = { minutes, start, end ->
                viewModel.update {
                    it.copy(preClassMinutes = minutes, preClassStartSection = start, preClassEndSection = end)
                }
                showPreClassDialog = false
            },
        )
    }
    if (showNextDayDialog) {
        NextDayTimeDialog(
            hour = settings.nextDayHour,
            minute = settings.nextDayMinute,
            onDismiss = { showNextDayDialog = false },
            onConfirm = { hour, minute ->
                viewModel.update { it.copy(nextDayHour = hour, nextDayMinute = minute) }
                showNextDayDialog = false
            },
        )
    }
    if (showInClassDialog) {
        InClassTimingDialog(
            mode = settings.inClassTimingMode,
            leadMinutes = settings.inClassLeadMinutes,
            onDismiss = { showInClassDialog = false },
            onConfirm = { mode, minutes ->
                viewModel.update { it.copy(inClassTimingMode = mode, inClassLeadMinutes = minutes) }
                showInClassDialog = false
            },
        )
    }
}

@Composable
fun CourseReminderAppearanceScreen(
    viewModel: CourseReminderViewModel = viewModel(),
) {
    val settings by viewModel.settings.collectAsState()
    val context = LocalContext.current
    val islandSupported = remember { SuperIslandNotification.isSupported(context) }
    var showPreview by remember { mutableStateOf(false) }
    var confirmDisableNetworkPause by remember { mutableStateOf(false) }
    var showPromotedPermissionPrompt by remember { mutableStateOf(false) }
    var shizukuRunning by remember { mutableStateOf(ShizukuRingerController.isRunning()) }
    var shizukuAuthorized by remember { mutableStateOf(ShizukuRingerController.isAuthorized()) }
    var previewCourses by remember { mutableStateOf<List<Course>>(emptyList()) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var rulesDraft by remember(settings.labelRules) { mutableStateOf(settings.labelRules) }
    var overridesDraft by remember(settings.labelOverrides) { mutableStateOf(settings.labelOverrides) }
    val previewSettings = settings.copy(labelRules = rulesDraft, labelOverrides = overridesDraft)

    LaunchedEffect(Unit) {
        previewCourses = withContext(Dispatchers.IO) { viewModel.previewCourses() }
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                shizukuRunning = ShizukuRingerController.isRunning()
                shizukuAuthorized = ShizukuRingerController.isAuthorized()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun selectNotificationStyle(style: Int) {
        viewModel.update { it.copy(notificationStyle = style) }
        if (style == ReminderPreference.STYLE_LIVE && Build.VERSION.SDK_INT >= 36 &&
            !canPostPromotedNotifications(context)
        ) {
            showPromotedPermissionPrompt = true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionTitle("通知样式")
        ReminderCard {
            listOf(
                ReminderPreference.STYLE_PLAIN to "普通通知",
                ReminderPreference.STYLE_LIVE to "实时通知",
            ).plus(if (islandSupported) listOf(ReminderPreference.STYLE_ISLAND to "小米超级岛") else emptyList())
                .forEach { (style, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectNotificationStyle(style) }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = settings.notificationStyle == style,
                            onClick = { selectNotificationStyle(style) },
                        )
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
        }

        if (settings.notificationStyle == ReminderPreference.STYLE_ISLAND && islandSupported) {
            SectionTitle("超级岛内容")
            ReminderCard {
                Text(
                    text = when {
                        !shizukuRunning -> "启动并授权 Shizuku 后，由独立服务生成并提交超级岛卡片。"
                        !shizukuAuthorized -> "Shizuku 未授权，当前使用应用本地发送。"
                        else -> "Shizuku 已授权，优先通过独立服务提交卡片。若连接失败，将由应用本地发送。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp),
                )
                if (!shizukuAuthorized) {
                    TextButton(
                        onClick = {
                            if (!shizukuRunning) {
                                ShizukuRingerController.openActivation(context)
                            } else {
                                ShizukuRingerController.requestPermission { granted ->
                                    shizukuAuthorized = granted
                                    viewModel.rescheduleCurrentSettings()
                                }
                            }
                        },
                        modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
                    ) { Text(if (shizukuRunning) "授权 Shizuku" else "启动 / 安装 Shizuku") }
                }
            }
            ReminderCard {
                ReminderSwitchRow(
                    title = "发送时暂时限制小米服务框架联网",
                    summary = "需授权 Shizuku。发送超级岛通知后约 100 毫秒恢复，期间可能影响小米推送。服务异常退出可能导致限制未解除。",
                    checked = settings.islandNetworkPause,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            viewModel.update { it.copy(islandNetworkPause = true) }
                        } else {
                            confirmDisableNetworkPause = true
                        }
                    },
                )
                CardDivider()
                SlotDropdownRow("超级岛左侧", settings.islandLeftMode) { mode ->
                    viewModel.update { it.copy(islandLeftMode = mode) }
                }
                CardDivider()
                SlotDropdownRow("超级岛右侧", settings.islandRightMode) { mode ->
                    viewModel.update { it.copy(islandRightMode = mode) }
                }
                CardDivider()
                SlotDropdownRow("息屏显示", settings.islandAodMode) { mode ->
                    viewModel.update { it.copy(islandAodMode = mode) }
                }
                CardDivider()
                SlotDropdownRow("课中右侧", settings.inClassIslandRightMode) { mode ->
                    viewModel.update { it.copy(inClassIslandRightMode = mode) }
                }
            }
        } else if (settings.notificationStyle == ReminderPreference.STYLE_LIVE) {
            ReminderCard {
                SlotDropdownRow("实时通知右侧", settings.liveRightMode) { mode ->
                    viewModel.update { it.copy(liveRightMode = mode) }
                }
            }
        }

        SectionTitle("课程与地点缩写")
        ReminderCard {
            ScopeDropdownRow(settings.labelScope) { scope ->
                viewModel.update { it.copy(labelScope = scope) }
            }
            CardDivider()
            OutlinedTextField(
                value = rulesDraft,
                onValueChange = { rulesDraft = it },
                label = { Text("本地缩写规则") },
                supportingText = { Text("每行填写 原文=缩写，例如：大学英语=英语") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth().padding(12.dp),
            )
            OutlinedTextField(
                value = overridesDraft,
                onValueChange = { overridesDraft = it },
                label = { Text("手动显示文本") },
                supportingText = { Text("每行填写 课程原文=希望显示的文本") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            )
            TextButton(
                onClick = {
                    viewModel.update { it.copy(labelRules = rulesDraft, labelOverrides = overridesDraft) }
                    showPreview = true
                },
                modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
            ) { Text("保存并预览缩写") }
        }
    }

    if (showPreview) {
        AlertDialog(
            onDismissRequest = { showPreview = false },
            title = { Text("缩写预览") },
            text = {
                if (previewCourses.isEmpty()) {
                    Text("课表中还没有课程")
                } else {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        previewCourses.take(12).forEach { course ->
                            Column {
                                Text(
                                    "${course.name} → ${ReminderLabelFormatter.course(course.name, previewSettings)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                if (course.location.isNotBlank()) {
                                    Text(
                                        "${course.location} → ${ReminderLabelFormatter.location(course.location, previewSettings)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPreview = false }) { Text("完成") } },
        )
    }
    if (confirmDisableNetworkPause && settings.islandNetworkPause) {
        AlertDialog(
            onDismissRequest = { confirmDisableNetworkPause = false },
            title = { Text("关闭联网限制？") },
            text = { Text("关闭后，课程提醒可能无法显示在小米超级岛上。确定要关闭吗？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisableNetworkPause = false
                    viewModel.update { it.copy(islandNetworkPause = false) }
                }) { Text("确认关闭") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisableNetworkPause = false }) { Text("保持开启") }
            },
        )
    }
    if (showPromotedPermissionPrompt) {
        AlertDialog(
            onDismissRequest = { showPromotedPermissionPrompt = false },
            title = { Text("申请实时通知权限") },
            text = { Text("授权后，系统可以在通知区域持续显示课程倒计时和课中状态。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showPromotedPermissionPrompt = false
                        openPromotedSettings(context)
                    },
                ) { Text("前往授权") }
            },
            dismissButton = {
                TextButton(onClick = { showPromotedPermissionPrompt = false }) { Text("稍后") }
            },
        )
    }
}

@Composable
private fun ReminderCard(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        content = content,
    )
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 8.dp, top = 4.dp),
    )
}

@Composable
private fun CardDivider() {
    HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun ReminderSwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = 12.dp, top = 13.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun PreferenceNavigationRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun PermissionRow(
    title: String,
    good: Boolean?,
    status: String,
    summary: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            if (summary != null) {
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Text(
            status,
            color = if (good == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun PreClassSettingsDialog(
    settings: ReminderSettings,
    totalSections: Int,
    onDismiss: () -> Unit,
    onConfirm: (minutes: Int, start: Int, end: Int) -> Unit,
) {
    var minutes by remember(settings.preClassMinutes) { mutableIntStateOf(settings.preClassMinutes) }
    var start by remember(settings.preClassStartSection) { mutableIntStateOf(settings.preClassStartSection.coerceIn(1, totalSections)) }
    var end by remember(settings.preClassEndSection, totalSections) {
        mutableIntStateOf(if (settings.preClassEndSection == 0) totalSections else settings.preClassEndSection.coerceIn(1, totalSections))
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("课前提醒设置") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("提前时间", style = MaterialTheme.typography.labelLarge)
                NumberWheel(
                    range = ReminderPreference.MIN_MINUTES..ReminderPreference.MAX_MINUTES,
                    selected = minutes,
                    onSelectedChange = { minutes = it },
                    suffix = " 分钟",
                    itemHeight = 34.dp,
                    visibleCount = 3,
                )
                Text("提醒节次范围", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NumberWheel(
                        range = 1..totalSections,
                        selected = start,
                        onSelectedChange = { value -> start = value; if (end < value) end = value },
                        suffix = "节",
                        itemHeight = 34.dp,
                        visibleCount = 3,
                        modifier = Modifier.weight(1f),
                    )
                    Text("至")
                    NumberWheel(
                        range = start..totalSections,
                        selected = end.coerceIn(start, totalSections),
                        onSelectedChange = { end = it },
                        suffix = "节",
                        itemHeight = 34.dp,
                        visibleCount = 3,
                        modifier = Modifier.weight(1f),
                    )
                }
                Text("结束节次选到最后一节表示不限", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(minutes, start, if (end >= totalSections) 0 else end) }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun NextDayTimeDialog(
    hour: Int,
    minute: Int,
    onDismiss: () -> Unit,
    onConfirm: (hour: Int, minute: Int) -> Unit,
) {
    var selectedHour by remember(hour) { mutableIntStateOf(hour) }
    var selectedMinute by remember(minute) { mutableIntStateOf(minute) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("次日提醒时间") },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NumberWheel(
                    range = 0..23,
                    selected = selectedHour,
                    onSelectedChange = { selectedHour = it },
                    suffix = "时",
                    itemHeight = 38.dp,
                    visibleCount = 3,
                    modifier = Modifier.weight(1f),
                )
                NumberWheel(
                    range = 0..59,
                    selected = selectedMinute,
                    onSelectedChange = { selectedMinute = it },
                    suffix = "分",
                    itemHeight = 38.dp,
                    visibleCount = 3,
                    modifier = Modifier.weight(1f),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(selectedHour, selectedMinute) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun InClassTimingDialog(
    mode: Int,
    leadMinutes: Int,
    onDismiss: () -> Unit,
    onConfirm: (mode: Int, minutes: Int) -> Unit,
) {
    var selectedMode by remember(mode) { mutableIntStateOf(mode) }
    var selectedMinutes by remember(leadMinutes) { mutableIntStateOf(leadMinutes) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("课中提醒时间") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                NumberWheel(
                    range = ReminderPreference.IN_CLASS_FULL..ReminderPreference.IN_CLASS_BEFORE_END,
                    selected = selectedMode,
                    onSelectedChange = { selectedMode = it },
                    itemHeight = 40.dp,
                    visibleCount = 3,
                    suffix = if (selectedMode == ReminderPreference.IN_CLASS_FULL) "全程" else "下课前",
                )
                if (selectedMode == ReminderPreference.IN_CLASS_BEFORE_END) {
                    NumberWheel(
                        range = 0..60,
                        selected = selectedMinutes,
                        onSelectedChange = { selectedMinutes = it },
                        suffix = "分钟",
                        itemHeight = 36.dp,
                        visibleCount = 3,
                    )
                }
                Text(
                    if (selectedMode == ReminderPreference.IN_CLASS_FULL) "课程开始后显示状态与下课倒计时"
                    else "在下课前指定时间显示课程状态",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(selectedMode, selectedMinutes) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun SlotDropdownRow(title: String, selected: Int, onSelected: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val options = listOf("课程名", "上课地点", "倒计时")
    Row(
        modifier = Modifier.fillMaxWidth().clickable { expanded = true }.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(options[selected.coerceIn(0, options.lastIndex)], color = MaterialTheme.colorScheme.onSurfaceVariant)
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    onClick = { expanded = false; onSelected(index) },
                )
            }
        }
    }
}

@Composable
private fun ScopeDropdownRow(scope: Int, onSelected: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val options = listOf(
        ReminderPreference.LABEL_SCOPE_OFF to "关闭",
        ReminderPreference.LABEL_SCOPE_LOCATION to "只精简地点",
        ReminderPreference.LABEL_SCOPE_COURSE to "只精简课程名",
        ReminderPreference.LABEL_SCOPE_BOTH to "课程名和地点",
    )
    Row(
        modifier = Modifier.fillMaxWidth().clickable { expanded = true }.padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("缩写范围", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(options.first { it.first == scope }.second, color = MaterialTheme.colorScheme.onSurfaceVariant)
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = { expanded = false; onSelected(value) },
                )
            }
        }
    }
}

private fun sectionSummary(settings: ReminderSettings, total: Int): String {
    val end = settings.preClassEndSection
    return when {
        settings.preClassStartSection <= 1 && (end <= 0 || end >= total) -> "全部节次"
        end <= 0 || end >= total -> "第 ${settings.preClassStartSection} 节起"
        settings.preClassStartSection <= 1 -> "第 $end 节前"
        else -> "第 ${settings.preClassStartSection}–$end 节"
    }
}

private fun formatTime(hour: Int, minute: Int) = "%02d:%02d".format(hour, minute)

private fun styleLabel(style: Int, islandSupported: Boolean): String = when (style) {
    ReminderPreference.STYLE_PLAIN -> "普通通知"
    ReminderPreference.STYLE_ISLAND -> if (islandSupported) "超级岛" else "实时通知"
    else -> "实时通知"
}

private fun testActionLabel(settings: ReminderSettings, islandSupported: Boolean): String = when {
    settings.notificationStyle == ReminderPreference.STYLE_ISLAND && islandSupported -> "测试小米超级岛"
    settings.notificationStyle == ReminderPreference.STYLE_LIVE -> "测试实时通知"
    else -> "测试通知"
}

private fun dndLabel(mode: Int) = when (mode) {
    ReminderPreference.DND_TOTAL -> "完全勿扰"
    ReminderPreference.DND_PRIORITY -> "勿扰模式"
    else -> "静音模式"
}

private fun permissionCount(
    notification: Boolean,
    exact: Boolean,
    battery: Boolean,
    dnd: Boolean,
    promoted: Boolean,
    shizukuPending: Boolean,
): Int =
    listOf(!notification, Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !exact, !battery,
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !dnd, Build.VERSION.SDK_INT >= 36 && !promoted,
        shizukuPending).count { it }

private fun hasNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun canScheduleExactAlarms(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

private fun isIgnoringBatteryOptimizations(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

private fun canPostPromotedNotifications(context: Context): Boolean =
    Build.VERSION.SDK_INT < 36 ||
        context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications()

private fun openExactAlarmSettings(context: Context) = openSettingsIntent(
    context,
    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")),
)

private fun openBatterySettings(context: Context) = openSettingsIntent(
    context,
    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
)

private fun openDndSettings(context: Context) = openSettingsIntent(
    context,
    Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
)

private fun openPromotedSettings(context: Context) {
    val promotedIntent = Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(promotedIntent) }
        .onFailure {
            openSettingsIntent(
                context,
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                },
            )
        }
}

private fun openAppDetails(context: Context) = openSettingsIntent(
    context,
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
)

private fun openSettingsIntent(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
