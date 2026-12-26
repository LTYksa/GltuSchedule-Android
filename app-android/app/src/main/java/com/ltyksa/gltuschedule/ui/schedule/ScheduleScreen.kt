// GLTU 课表 App —— 课表主界面（周视图网格 + 日视图列表）
// 自适应手机宽度；支持自定义壁纸；非本周课程灰显；节假日屏蔽。
package com.ltyksa.gltuschedule.ui.schedule

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import com.ltyksa.gltuschedule.ui.navigation.LocalTabPadding
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import ui.feice.mochi.shape.MochiRoundedRectangle
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.School
import androidx.compose.material3.DrawerState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ltyksa.gltuschedule.campus.*
import com.ltyksa.gltuschedule.data.BackgroundImageStore
import com.ltyksa.gltuschedule.data.Classroom
import com.ltyksa.gltuschedule.data.CourseColor
import com.ltyksa.gltuschedule.data.GltuTimeTable
import com.ltyksa.gltuschedule.data.HolidayManager
import com.ltyksa.gltuschedule.data.TimeSlot
import com.ltyksa.gltuschedule.data.weekdayLabel
import com.ltyksa.gltuschedule.model.Course
import com.ltyksa.gltuschedule.ui.common.GlassDialog
import com.ltyksa.gltuschedule.ui.common.ScheduleButton
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.math.ceil
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiSegmentedControl

private val TIME_COL_W = 40.dp
private val ROW_H = 56.dp

/** 日期行高度：留足空间让节假日标记「假」完整显示。 */
private val DATE_ROW_H = 72.dp
private val DATE_BOX = 30.dp

/** 非本周课程统一用灰色。 */
private val DIM_GRAY = Color(0xFF9E9E9E)

/** 调休（补课）标记色。 */
private val MAKEUP_COLOR = Color(0xFFB26A00)

@Composable
fun ScheduleScreen(
    viewModel: ScheduleViewModel,
    drawerState: DrawerState,
    campus: CampusModel,
    onCampus: () -> Unit,
    onExams: () -> Unit,
    onAddCourse: () -> Unit = {},
    onEditCourse: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val week by viewModel.selectedWeek.collectAsStateWithLifecycle()
    val semester by viewModel.semesterName.collectAsStateWithLifecycle()
    val mode by viewModel.viewMode.collectAsStateWithLifecycle()
    val timeSlots by viewModel.visibleTimeSlots.collectAsStateWithLifecycle()
    val selectedDay by viewModel.selectedDay.collectAsStateWithLifecycle()
    val dayOrder by viewModel.dayOrder.collectAsStateWithLifecycle()
    val weekStart by viewModel.weekStart.collectAsStateWithLifecycle()
    val showAllWeeks by viewModel.showAllWeeks.collectAsStateWithLifecycle()
    val firstMonday by viewModel.firstMonday.collectAsStateWithLifecycle()
    val blockSettings by viewModel.blockSettings.collectAsStateWithLifecycle()
    val makeupRules by viewModel.makeupRules.collectAsStateWithLifecycle()
    val effectiveDates by viewModel.effectiveDates.collectAsStateWithLifecycle()
    val allCourses by viewModel.allCourses.collectAsStateWithLifecycle()
    val hasBackground by viewModel.hasBackground.collectAsStateWithLifecycle()
    val bgVersion by viewModel.backgroundVersion.collectAsStateWithLifecycle()

    var origin by remember { mutableStateOf<Rect?>(null) }
    var detailCourse by remember { mutableStateOf<Course?>(null) }
    var showWeekPicker by remember { mutableStateOf(false) }

    val windowWidth = LocalWindowInfo.current.containerSize.width
    val drawerWidth = with(LocalDensity.current) { (windowWidth * .82f).toDp().coerceAtMost(360.dp) }

    val lifecycleOwner = LocalLifecycleOwner.current
    val background by produceState<ImageBitmap?>(null, lifecycleOwner, hasBackground, bgVersion) {
        if (!hasBackground) return@produceState
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                value = withContext(Dispatchers.IO) { BackgroundImageStore.loadScaled(context)?.asImageBitmap() }
                kotlinx.coroutines.awaitCancellation()
            } finally {
                // 停止显示时释放引用，避免回收仍在绘制的 Bitmap。
                value = null
            }
        }
    }

    // 假期数据版本号：后台同步完成 / 手动同步 / 改开关后会 +1，用来触发下面的重算
    val holidayVersion by HolidayManager.version.collectAsStateWithLifecycle()

    val today by viewModel.today.collectAsStateWithLifecycle()
    val exams by remember(campus, campus.owner) { campus.exams() }.collectAsStateWithLifecycle(emptyList())
    val examsByDay = remember(exams, campus.owner) { scheduleExams(exams.filter { it.owner == campus.owner }) }
    var selectedExam by remember(campus.owner) { mutableStateOf<ExamSelection?>(null) }
    val allSlots by viewModel.timeSlots.collectAsStateWithLifecycle()
    val pager = rememberPagerState(initialPage = week - 1) { WEEK_COUNT }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { viewModel.selectWeek(it + 1) }
    }
    LaunchedEffect(week) {
        if (pager.settledPage != week - 1) pager.animateScrollToPage(week - 1)
    }
    fun goToWeek(target: Int) {
        scope.launch { pager.animateScrollToPage(target.coerceIn(1, WEEK_COUNT) - 1) }
    }

    LaunchedEffect(Unit) { viewModel.refreshSemesterInfo() }

    // 从后台回到前台时重读设置与"今天"（跨零点后日期高亮才会跟着变）
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshSemesterInfo()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    ModalNavigationDrawer(
        gesturesEnabled = drawerState.isOpen,
        drawerState = drawerState,
        drawerContent = {
            ScheduleSettingsDrawer(
                viewModel = viewModel,
                modifier = Modifier.requiredWidth(drawerWidth),
                onClose = { scope.launch { drawerState.close() } },
            )
        },
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            background?.let { wallpaper ->
                // 壁纸铺满整屏：Crop 保证不留边；裁切输出已是屏幕比例，不会被二次裁掉内容
                Image(
                    bitmap = wallpaper,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                // 渐变蒙层：顶部（顶栏/日期行）稍重，保证花哨壁纸上文字依然清晰
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.00f to MaterialTheme.colorScheme.surface.copy(alpha = 0.66f),
                                0.28f to MaterialTheme.colorScheme.surface.copy(alpha = 0.40f),
                                1.00f to MaterialTheme.colorScheme.surface.copy(alpha = 0.32f),
                            ),
                        ),
                )
            }

            CampusPull(onCampus) {
                Column(modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
                    ScheduleTopBar(
                        onCampus = onCampus,
                        week = pager.currentPage + 1,
                        semester = semester.ifBlank {
                            val start = pageDates(firstMonday, weekStart, pager.currentPage).first()
                            "${start.monthValue}月${start.dayOfMonth}日 — ${start.plusDays(6).monthValue}月${start.plusDays(6).dayOfMonth}日"
                        },
                        mode = mode,
                        onOpenSettings = { scope.launch { drawerState.open() } },
                        onPrevWeek = { goToWeek(pager.currentPage) },
                        onNextWeek = { goToWeek(pager.currentPage + 2) },
                        onPickWeek = { showWeekPicker = true },
                        onModeChange = viewModel::setViewMode,
                        onAdd = onAddCourse,
                    )

                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        key = { it },
                    ) { page ->
                        val weekDates = remember(firstMonday, weekStart, page) { pageDates(firstMonday, weekStart, page) }
                        val todayIndex = weekDates.indexOf(today)
                        // ① 假期名 —— 纯粹的日历事实，**不随屏蔽开关变化**（关掉屏蔽后日期上依然显示"校运会"）
                        val holidayLabels = remember(weekDates, holidayVersion) {
                            weekDates.map { d -> HolidayManager.holidayNameOf(context, d) }
                        }
                        // ② 是否屏蔽 —— 受三个开关控制，只决定"课程显示/隐藏"，不影响上面的假期名
                        val blockedDays = remember(weekDates, blockSettings, holidayVersion) {
                            weekDates.map { d -> HolidayManager.isBlocked(context, d) }
                        }
                        // ③ 调休标记 —— 调休上班日要显示「调·补周三」这样的提示
                        val makeupOfDay = remember(weekDates, makeupRules) {
                            weekDates.map { d -> makeupRules[d] }
                        }
                        // 日期下标：调休标记 > 假期名 > 纯周末被屏蔽时的「周末」
                        val dateLabels = remember(holidayLabels, blockedDays, weekDates, makeupOfDay) {
                            weekDates.indices.map { i ->
                                makeupOfDay[i]?.let { "调·${weekdayLabel(it.sourceWeekday)}" }
                                    ?: holidayLabels[i]
                                    ?: if (blockedDays[i] && HolidayManager.isWeekend(weekDates[i])) "周末" else null
                            }
                        }
                        val makeupFlags = remember(makeupOfDay) { makeupOfDay.map { it != null } }

                        val selectedIndex = remember(selectedDay, weekDates) {
                            weekDates.indexOfFirst { DayOfWeek.from(it) == selectedDay }
                        }
                        val selectedDayLabel = if (selectedIndex >= 0) dateLabels.getOrNull(selectedIndex) else null
                        val selectedDayBlocked = selectedIndex >= 0 && blockedDays.getOrNull(selectedIndex) == true

                        Column(Modifier.fillMaxSize()) {
                            if (mode == ScheduleViewMode.WEEK) {
                                WeekDateRow(
                                    dates = weekDates,
                                    dayOrder = dayOrder,
                                    todayIndex = todayIndex,
                                    selectedDay = selectedDay,
                                    labels = dateLabels,
                                    blocked = blockedDays,
                                    makeup = makeupFlags,
                                    // 只切换选中日期，不跳日视图（只有点「日」按钮才切换）
                                    onPickDay = { day -> viewModel.selectDay(day) },
                                )
                                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = .09f))
                                WeekGridView(
                                    examsByDay = examsByDay,
                                    onExamClick = { selectedExam = it },
                                    courses = allCourses,
                                    timeSlots = timeSlots,
                                    dayOrder = dayOrder,
                                    weekDates = weekDates,
                                    firstMonday = firstMonday,
                                    showAllWeeks = showAllWeeks,
                                    effectiveDates = effectiveDates,
                                    blockedDaysByIndex = blockedDays,
                                    onWallpaper = background != null,
                                    onCourseClick = { course, rect -> origin = rect; detailCourse = course },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                                )
                            } else {
                                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = .09f))
                                val date = weekDates[selectedIndex]
                                val source = effectiveDates[date] ?: date
                                val selectedSourceWeek = teachingWeek(firstMonday, source)
                                val dayCourses = remember(allCourses, source, selectedSourceWeek, showAllWeeks) {
                                    allCourses.filter { it.dayOfWeek == source.dayOfWeek &&
                                        (showAllWeeks || it.occursOnWeek(selectedSourceWeek)) }.sortedBy { it.startIndex }
                                }
                                val dayLabel = "${date.monthValue}月${date.dayOfMonth}日 ${weekdayLabel(selectedDay)}"
                                DayListView(
                                    dayLabel = dayLabel,
                                    exams = examsByDay[date].orEmpty(),
                                    slots = allSlots,
                                    onExamClick = { selectedExam = it },
                                    courses = dayCourses,
                                    currentWeek = selectedSourceWeek,
                                    holidayName = selectedDayLabel,
                                    blocked = selectedDayBlocked,
                                    makeup = selectedIndex >= 0 && makeupFlags.getOrNull(selectedIndex) == true,
                                    makeupText = if (selectedIndex >= 0) makeupOfDay.getOrNull(selectedIndex)?.summary
                                    else null,
                                    onWallpaper = background != null,
                                    onCourseClick = { course, rect -> origin = rect; detailCourse = course },
                                    onAdd = onAddCourse,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showWeekPicker) {
        WeekPickerDialog(
            current = week,
            firstMonday = firstMonday,
            onPick = { goToWeek(it); showWeekPicker = false },
            onDismiss = { showWeekPicker = false },
        )
    }

    selectedExam?.let { selection ->
        ExamDetails(
            selection = selection,
            onDismiss = { selectedExam = null },
            onCourse = { selectedExam = null; origin = null; detailCourse = it },
            onExams = { selectedExam = null; onExams() },
        )
    }

    detailCourse?.let { c ->
        CourseDetailDialog(
            origin = origin,
            course = c,
            onDismiss = { detailCourse = null },
            onEdit = { detailCourse = null; onEditCourse(c.id) },
            onDelete = { detailCourse = null; viewModel.deleteCourse(c.id) },
        )
    }
}

// ===================== 顶部栏 =====================

@Composable
private fun ScheduleTopBar(
    onCampus: () -> Unit,
    week: Int,
    semester: String,
    mode: ScheduleViewMode,
    onOpenSettings: () -> Unit,
    onPrevWeek: () -> Unit,
    onNextWeek: () -> Unit,
    onPickWeek: () -> Unit,
    onModeChange: (ScheduleViewMode) -> Unit,
    onAdd: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MochiIconButton(onClick = onOpenSettings) {
                Icon(Icons.Filled.Menu, "课表设置")
            }
            Column(Modifier.weight(1f).clip(MochiRoundedRectangle(14.dp)).clickable(onClick = onPickWeek).padding(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("第 $week 周", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Icon(Icons.Filled.ArrowDropDown, "选择周次")
                }
                Text(semester, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            MochiIconButton(onClick = onCampus) { Icon(Icons.Filled.School, "校园生活") }
            MochiIconButton(onClick = onAdd, style = MochiButtonStyle.Filled) { Icon(Icons.Filled.Add, "添加课程", tint = MaterialTheme.colorScheme.onPrimary) }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            MochiIconButton(onClick = onPrevWeek, enabled = week > 1, style = MochiButtonStyle.Text) {
                Icon(Icons.Filled.ChevronLeft, "上一周")
            }
            MochiSegmentedControl(
                selectedIndex = if (mode == ScheduleViewMode.WEEK) 0 else 1,
                onSelect = { onModeChange(if (it == 0) ScheduleViewMode.WEEK else ScheduleViewMode.DAY) },
                items = remember { persistentListOf("周课表", "日课表") },
                modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
            )
            MochiIconButton(onClick = onNextWeek, enabled = week < WEEK_COUNT, style = MochiButtonStyle.Text) {
                Icon(Icons.Filled.ChevronRight, "下一周")
            }
        }
    }
}

// ===================== 日期行 =====================

@Composable
private fun WeekDateRow(
    dates: List<LocalDate>,
    dayOrder: List<Pair<String, DayOfWeek>>,
    todayIndex: Int,
    selectedDay: DayOfWeek,
    /** 假期名 / 调休标记（日历事实，不随屏蔽开关变化）。 */
    labels: List<String?>,
    /** 是否屏蔽课程（受开关控制，只影响底色与文字颜色）。 */
    blocked: List<Boolean>,
    /** 是否是调休上班日（要补课）。 */
    makeup: List<Boolean>,
    onPickDay: (DayOfWeek) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .width(TIME_COL_W)
                .height(DATE_ROW_H),
            contentAlignment = Alignment.Center,
        ) {
            val month = dates.firstOrNull()?.monthValue
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    month?.toString() ?: "",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text("月", style = MaterialTheme.typography.labelSmall)
            }
        }
        BoxWithConstraints(modifier = Modifier.weight(1f)) {
            val colW = maxWidth / 7
            Row {
                dayOrder.forEachIndexed { idx, (label, day) ->
                    val date = dates.getOrNull(idx)
                    val isToday = idx == todayIndex
                    val isSelected = day == selectedDay
                    val holidayLabel = labels.getOrNull(idx)
                    val isBlocked = blocked.getOrNull(idx) == true
                    val isMakeup = makeup.getOrNull(idx) == true
                    Column(
                        modifier = Modifier
                            .width(colW)
                            .height(DATE_ROW_H)
                            .clickable { onPickDay(day) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(5.dp))
                        Box(
                            modifier = Modifier
                                .size(DATE_BOX)
                                .clip(ui.feice.mochi.shape.MochiCapsule)
                                .background(
                                    animateColorAsState(when {
                                        isBlocked -> MaterialTheme.colorScheme.errorContainer
                                        isToday -> MaterialTheme.colorScheme.primary
                                        isMakeup -> MAKEUP_COLOR.copy(alpha = 0.16f)
                                        isSelected -> MaterialTheme.colorScheme.primaryContainer
                                        else -> Color.Transparent
                                    }, label = "日期选中").value
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = date?.dayOfMonth?.toString() ?: "",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                color = when {
                                    isBlocked -> MaterialTheme.colorScheme.onErrorContainer
                                    isToday -> MaterialTheme.colorScheme.onPrimary
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                        Spacer(Modifier.height(3.dp))
                        // 假期名 / 调休标记：始终显示（不管有没有开屏蔽）
                        if (holidayLabel != null) {
                            Text(
                                text = holidayLabel,
                                fontSize = 9.sp,
                                lineHeight = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (isBlocked || isMakeup) FontWeight.Medium
                                else FontWeight.Normal,
                                color = when {
                                    isBlocked -> MaterialTheme.colorScheme.error
                                    isMakeup -> MAKEUP_COLOR
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 1.dp),
                            )
                        } else {
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
            }
        }
    }
}

// ===================== 周视图网格 =====================

@Composable
internal fun WeekGridView(
    examsByDay: Map<LocalDate, List<ScheduledExam>>,
    onExamClick: (ExamSelection) -> Unit,
    /** 全部课程。**不能预筛周次** —— 调休日的周次要按源日期算。 */
    courses: List<Course>,
    timeSlots: List<TimeSlot>,
    dayOrder: List<Pair<String, DayOfWeek>>,
    weekDates: List<LocalDate>,
    firstMonday: LocalDate,
    showAllWeeks: Boolean,
    /** 调休日 → 它代替的那一天（连周次一起搬）。 */
    effectiveDates: Map<LocalDate, LocalDate>,
    blockedDaysByIndex: List<Boolean>,
    onWallpaper: Boolean,
    onCourseClick: (Course, Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val fontScale = LocalDensity.current.fontScale
    val axis = remember(timeSlots, weekDates, examsByDay, fontScale) {
        ExamTimeline(timeSlots, weekDates.flatMap { examsByDay[it].orEmpty() }, fontScale.coerceAtLeast(1f))
    }
    if (axis.height == 0f) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text("作息节次未初始化", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val vScroll = rememberScrollState()


    BoxWithConstraints(modifier = modifier) {
        val dayColW = (maxWidth - TIME_COL_W) / 7
        // 找不到节次时返回 -1（而不是 0）。返回 0 会把"超出显示节数"的课
        // 画到第一行（08:20），视觉上完全错位。
        val rowIndexOf: (Int) -> Int = { idx -> timeSlots.indexOfFirst { it.index == idx } }

        Column(modifier = Modifier.verticalScroll(vScroll).padding(bottom = LocalTabPadding.current.calculateBottomPadding() + 8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(ROW_H * axis.height),
            ) {
                timeSlots.forEachIndexed { row, _ ->
                    Box(
                        modifier = Modifier
                            .offset(x = TIME_COL_W, y = ROW_H * axis.rows[row])
                            .width(dayColW * 7)
                            .height(0.5.dp)
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .09f)),
                    )
                }
                Box(
                    modifier = Modifier
                        .offset(x = TIME_COL_W, y = 0.dp)
                        .width(0.5.dp)
                        .height(ROW_H * axis.height)
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = .09f)),
                )

                // 左侧时间列：节次号 + 「上课 / 下课」两行紧贴
                timeSlots.forEachIndexed { row, slot ->
                    Box(
                        modifier = Modifier
                            .offset(x = 0.dp, y = ROW_H * axis.rows[row])
                            .size(TIME_COL_W, ROW_H),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                slot.index.toString(),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "${slot.startTime}\n${slot.endTime}",
                                fontSize = 8.sp,
                                lineHeight = 9.5.sp,
                                textAlign = TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // 课程格子：逐列处理，调休日按「源日期」取星期与周次
                dayOrder.forEachIndexed { colIdx, (_, _) ->
                    val date = weekDates.getOrNull(colIdx) ?: return@forEachIndexed
                    // 被屏蔽的日期不排课（调休日不会被屏蔽，见 HolidayManager.isBlockedPure）
                    val blocked = blockedDaysByIndex.getOrNull(colIdx) == true

                    val eff = effectiveDates[date] ?: date
                    val isMakeup = eff != date
                    val effWeek = teachingWeek(firstMonday, eff)

                    val raw = if (blocked) emptyList() else courses.filter {
                        it.dayOfWeek == eff.dayOfWeek && rowIndexOf(it.startIndex) >= 0
                    }
                    val current = raw.filter { it.occursOnWeek(effWeek) }
                    val currentNames = current.map { it.name }.toSet()
                    // 非本周课程：与本周课程同名的直接不显示（避免重复占位）
                    val others = if (showAllWeeks) {
                        raw.filter { !it.occursOnWeek(effWeek) && it.name !in currentNames }
                    } else {
                        emptyList()
                    }
                    val ordered = current + others

                    ordered.sortedBy { rowIndexOf(it.startIndex) }
                        .groupBy { rowIndexOf(it.startIndex) }
                        .forEach { (rowStart, group) ->
                            if (rowStart < 0 || rowStart > timeSlots.lastIndex) return@forEach
                            val laneW = dayColW / group.size
                            val currentCount = group.count { it.occursOnWeek(effWeek) }
                            group.forEachIndexed { lane, course ->
                                // 结束节次若超出显示范围，就画到最后一行，而不是跳回第 0 行
                                val endRow = rowIndexOf(course.endIndex)
                                    .let { if (it < 0) timeSlots.lastIndex else it }
                                    .coerceAtLeast(rowStart)
                                CourseGridCell(
                                    course = course,
                                    x = TIME_COL_W + dayColW * colIdx + laneW * lane,
                                    y = ROW_H * axis.rows[rowStart],
                                    width = laneW,
                                    height = ROW_H * (axis.rows[endRow] - axis.rows[rowStart] + 1f),
                                    dimmed = lane >= currentCount,
                                    makeup = isMakeup,
                                    onWallpaper = onWallpaper,
                                    onClick = { onCourseClick(course, it) },
                                )
                            }
                        }

                    // 考试始终使用实际日期，覆盖课程时可从面板查看原课。
                    examsByDay[date].orEmpty().forEach { item ->
                        val selection = ExamSelection(item, current.filter { item.conflicts(it, timeSlots) })
                        ExamGridCard(
                            selection,
                            Modifier.offset(x = TIME_COL_W + dayColW * colIdx, y = ROW_H * axis.position(item.start))
                                .size(dayColW, ROW_H * axis.size(item)),
                        ) { onExamClick(selection) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Modifier.coursePress(onClick: (Rect) -> Unit): Modifier {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) .95f else 1f, label = "课程按压")
    var rect by remember { mutableStateOf(Rect.Zero) }
    return onGloballyPositioned { rect = Rect(it.positionOnScreen(), it.size.toSize()) }
        .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .clickable(interactionSource = interactions, indication = null) { onClick(rect) }
}

/**
 * 课程格子：优先保证文字"看得清"。
 * 字号按列宽取 8.5–12sp（不再缩到 6sp 的瞎眼尺寸）；
 * 空间不足时按优先级取舍内容：课程名 > 地点 > 教师。
 */
@Composable
private fun CourseGridCell(
    course: Course,
    x: Dp,
    y: Dp,
    width: Dp,
    height: Dp,
    dimmed: Boolean,
    /** 是否是调休日补上来的课（要打「调」字标记）。 */
    makeup: Boolean,
    onWallpaper: Boolean,
    onClick: (Rect) -> Unit,
) {
    val base = if (dimmed) DIM_GRAY else CourseColor.of(course.name)
    // 文字用加深色，浅底上对比更清晰
    val surface = MaterialTheme.colorScheme.surface
    val textColor = lerp(base, MaterialTheme.colorScheme.onSurface, if (dimmed) .55f else .75f)
    // 有壁纸时格子底色更实，避免被照片干扰
    val fillAlpha = when {
        dimmed -> 0.10f
        onWallpaper -> 0.22f
        else -> 0.18f
    }
    val barAlpha = if (dimmed) 0.55f else 0.9f

    val innerW = (width.value - 11f).coerceAtLeast(10f)
    val innerH = (height.value - 10f).coerceAtLeast(8f)
    // sp → dp 的换算系数：系统字体放大时，同样的 sp 会占更多 dp，
    // 不换算会把行数/字数估多，导致文字被裁或过早出现省略号。
    val fontScale = LocalDensity.current.fontScale

    // 按列宽定字号（保证可读）
    val fontSize = when {
        width.value < 30f -> 8.5f
        width.value < 42f -> 9f
        width.value < 60f -> 10f
        else -> 12f
    }
    val lineH = fontSize * 1.24f
    val lineHDp = lineH * fontScale
    val maxLines = (innerH / lineHDp).toInt().coerceAtLeast(1)
    val charWidthDp = fontSize * fontScale
    val charsPerLine = (innerW / charWidthDp).toInt().coerceAtLeast(1).toFloat()
    fun linesOf(s: String): Int = ceil(s.length / charsPerLine).toInt().coerceAtLeast(1)

    // 优先级：课程名 > 地点 > 教师；放不下就从最后往前丢
    val visible = ArrayList<String>().apply {
        add(course.name)
        Classroom.shortLabel(course.location).takeIf { it.isNotBlank() }?.let { add(it) }
        course.teacher.takeIf { it.isNotBlank() }?.let { add(it) }
    }
    while (visible.size > 1 && visible.sumOf { linesOf(it) } > maxLines) {
        visible.removeAt(visible.lastIndex)
    }

    Box(
        modifier = Modifier
            .offset(x = x, y = y)
            .size(width, height)
            .padding(1.5.dp)
            .clip(MochiRoundedRectangle(11.dp))
            .background(lerp(surface, base, fillAlpha))
            .border(0.8.dp, base.copy(alpha = if (dimmed) 0.28f else 0.42f), MochiRoundedRectangle(11.dp))
            .coursePress(onClick),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(base.copy(alpha = barAlpha)),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 5.dp, top = 5.dp, end = 2.dp, bottom = 2.dp),
            verticalArrangement = Arrangement.Top,
        ) {
            visible.forEachIndexed { i, text ->
                Text(
                    text = text,
                    color = if (i == 0) textColor else textColor.copy(alpha = 0.9f),
                    letterSpacing = 0.sp,
                    fontSize = (if (i == 0) fontSize else fontSize - 0.5f).sp,
                    lineHeight = lineH.sp,
                    fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = linesOf(text).coerceAtMost(maxLines),
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // 调休标记：右下角的「调」字（右下通常是空白，不会挡住课程名）
        if (makeup) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 1.dp, bottom = 1.dp)
                    .clip(MochiRoundedRectangle(3.dp))
                    .background(MAKEUP_COLOR)
                    .padding(horizontal = 2.dp, vertical = 0.5.dp),
            ) {
                Text(
                    text = "调",
                    fontSize = 8.sp,
                    lineHeight = 9.sp,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

// ===================== 日视图 =====================

@Composable
internal fun DayListView(
    exams: List<ScheduledExam>,
    slots: List<TimeSlot>,
    onExamClick: (ExamSelection) -> Unit,
    dayLabel: String,
    courses: List<Course>,
    currentWeek: Int,
    holidayName: String?,
    blocked: Boolean,
    /** 调休日：要补课，显示「调」标记。 */
    makeup: Boolean,
    /** 调休摘要，如「补 10/8（周三）的课」。 */
    makeupText: String?,
    onWallpaper: Boolean,
    onCourseClick: (Course, Rect) -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(dayLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            // 调休优先展示：说明这天补的是哪天的课
            if (makeup && makeupText != null) {
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .clip(MochiRoundedRectangle(4.dp))
                        .background(MAKEUP_COLOR)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                ) {
                    Text("调", fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    makeupText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MAKEUP_COLOR,
                )
            } else if (holidayName != null) {
                // 假期名始终显示；后面跟的状态取决于是否被屏蔽
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (blocked) "$holidayName · 不排课" else holidayName,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (blocked) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (blocked) {
                Spacer(Modifier.width(8.dp))
                Text(
                    "周末 · 不排课",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        val entries = remember(courses, exams, slots, blocked) { dayItems(courses, exams, slots, blocked) }
        if (blocked && entries.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalTabPadding.current.calculateBottomPadding())
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "今天是${holidayName ?: "周末"}，课程已屏蔽 🎉",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    "可在设置中的「假期与调休」调整屏蔽方式",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return
        }
        if (entries.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalTabPadding.current.calculateBottomPadding())
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("这一天没有课", style = MaterialTheme.typography.titleMedium)
                ScheduleButton(style = MochiButtonStyle.Text, onClick = onAdd) { Text("添加课程") }
            }
            return
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 8.dp, end = 12.dp, bottom = LocalTabPadding.current.calculateBottomPadding() + 16.dp,
            ),
        ) {
            items(entries, key = {
                when (it) {
                    is DayItem.Lesson -> "course:${it.course.id}:${it.course.startIndex}"
                    is DayItem.ExamEntry -> "exam:${it.item.exam.key}"
                }
            }) { entry ->
                when (entry) {
                    is DayItem.Lesson -> DayCourseRow(
                        course = entry.course,
                        slots = slots,
                        dimmed = !entry.course.occursOnWeek(currentWeek),
                        onWallpaper = onWallpaper,
                        onClick = { onCourseClick(entry.course, it) },
                    )
                    is DayItem.ExamEntry -> ExamDayCard(entry.item) {
                        val conflicts = courses.filter {
                            !blocked && it.occursOnWeek(currentWeek) && entry.item.conflicts(it, slots)
                        }
                        onExamClick(ExamSelection(entry.item, conflicts))
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCourseRow(course: Course, slots: List<TimeSlot>, dimmed: Boolean, onWallpaper: Boolean, onClick: (Rect) -> Unit) {
    val accent = if (dimmed) DIM_GRAY else CourseColor.of(course.name)
    val rowFill = when {
        dimmed -> 0.10f
        onWallpaper -> 0.22f
        else -> 0.18f
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.width(54.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                slots.firstOrNull { it.index == course.startIndex }?.startTime ?: "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(30.dp)
                    .background(
                        if (dimmed) DIM_GRAY.copy(alpha = 0.5f)
                        else MaterialTheme.colorScheme.outlineVariant
                    ),
            )
            Text(
                slots.firstOrNull { it.index == course.endIndex }?.endTime ?: "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Surface(
            color = accent.copy(alpha = rowFill),
            shape = MochiRoundedRectangle(10.dp),
            modifier = Modifier
                .weight(1f)
                .coursePress(onClick),
        ) {
            Row {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .height(78.dp)
                        .background(accent.copy(alpha = if (dimmed) 0.5f else 0.9f)),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        course.name,
                        color = accent,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        Classroom.shortLabel(course.location).ifBlank { "地点待定" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (course.teacher.isNotBlank()) {
                        Text(
                            course.teacher,
                            style = MaterialTheme.typography.bodySmall,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Column(
                    modifier = Modifier.padding(end = 10.dp, top = 8.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        GltuTimeTable.rangeLabel(course.startIndex, course.endIndex),
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                    )
                    if (dimmed) {
                        Spacer(Modifier.height(4.dp))
                        Text("非本周", style = MaterialTheme.typography.labelSmall, color = DIM_GRAY)
                    }
                }
            }
        }
    }
}

// ===================== 周次选择 / 课程详情 =====================

@Composable
private fun WeekPickerDialog(
    current: Int,
    firstMonday: LocalDate?,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    GlassDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择周次") },
        text = {
            LazyColumn(modifier = Modifier.height(320.dp)) {
                items((1..WEEK_COUNT).toList(), key = { it }, contentType = { "week" }) { w ->
                    val range = firstMonday?.let { m ->
                        val s = m.plusWeeks((w - 1).toLong())
                        val e = s.plusDays(6)
                        "${s.monthValue}/${s.dayOfMonth} – ${e.monthValue}/${e.dayOfMonth}"
                    } ?: ""
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(w) }
                            .padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "第 $w 周",
                            fontWeight = if (w == current) FontWeight.Bold else FontWeight.Normal,
                            color = if (w == current) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.width(80.dp),
                        )
                        Text(
                            range,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = { ScheduleButton(style = MochiButtonStyle.Text, onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun CourseDetailDialog(
    origin: Rect?,
    course: Course,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) {
        GlassDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除课程") },
            text = { Text("确定删除「${course.name}」吗？") },
            confirmButton = {
                ScheduleButton(style = MochiButtonStyle.Text, onClick = { confirmDelete = false; onDelete() }) { Text("删除") }
            },
            dismissButton = {
                ScheduleButton(style = MochiButtonStyle.Text, onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
        return
    }

    var closing by remember { mutableStateOf(false) }
    GlassDialog(
        origin = origin,
        closeRequested = closing,
        onDismissRequest = onDismiss,
        title = { Text(course.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                InfoRow("教师", course.teacher.ifBlank { "—" })
                InfoRow("地点", Classroom.detailLabel(course.location).ifBlank { "—" })
                InfoRow(
                    "时间",
                    "${ScheduleViewModel.weekdayLabel(course.dayOfWeek)} " +
                        "${GltuTimeTable.rangeLabel(course.startIndex, course.endIndex)} " +
                        GltuTimeTable.rangeTime(course.startIndex, course.endIndex),
                )
                InfoRow("周次", course.displayWeeks)
                course.credit?.let { InfoRow("学分", it.toString()) }
            }
        },
        confirmButton = { ScheduleButton(style = MochiButtonStyle.Text, onClick = onEdit) { Text("编辑") } },
        dismissButton = {
            Row {
                ScheduleButton(style = MochiButtonStyle.Text, onClick = { confirmDelete = true }) { Text("删除") }
                ScheduleButton(style = MochiButtonStyle.Text, onClick = { closing = true }) { Text("关闭") }
            }
        },
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row {
        Text(
            "$label：",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}
