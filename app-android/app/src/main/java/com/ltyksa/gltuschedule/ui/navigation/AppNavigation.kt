// GLTU 课表 App —— 根界面导航
// 一级页面显示底部导航。二级页面使用返回栏，教务浏览器自带工具栏。
// 「关于」已并入设置页，不再单独占底部标签。
package com.ltyksa.gltuschedule.ui.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiTabBarDefaults
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.ltyksa.gltuschedule.campus.*
import com.ltyksa.gltuschedule.ui.edit.EditCourseScreen
import com.ltyksa.gltuschedule.ui.import.WebImportScreen
import com.ltyksa.gltuschedule.ui.schedule.ScheduleScreen
import com.ltyksa.gltuschedule.ui.schedule.ScheduleViewModel
import com.ltyksa.gltuschedule.ui.settings.SettingsPage
import com.ltyksa.gltuschedule.ui.settings.SettingsDetail
import com.ltyksa.gltuschedule.ui.settings.CourseReminderAppearanceScreen
import com.ltyksa.gltuschedule.ui.settings.SettingsScreen
import com.ltyksa.gltuschedule.ui.share.CourseShareScreen
import com.ltyksa.gltuschedule.ui.today.TodayScreen
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.awaitCancellation
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiTabBar
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.effect.glass.*

// Pages draw under the floating tab bar. Only scrollable content needs trailing space.
internal val LocalTabPadding = staticCompositionLocalOf { PaddingValues(0.dp) }

/** 一级导航目的地（带底部导航）。 */
enum class AppDestination(val route: String, val label: String, val icon: ImageVector) {
    SCHEDULE("schedule", "课表", Icons.Filled.DateRange),
    TODAY("today", "今日", Icons.Filled.Today),
    SETTINGS("settings", "设置", Icons.Filled.Settings),
}

/** 二级路由（带置顶返回栏）。 */
object Routes {
    const val CAMPUS = "campus"
    const val CAMPUS_SYNC = "campus_sync"
    const val PORTAL = "portal/{service}"

    fun portal(service: Service?) = "portal/" + (service?.name ?: "LOGIN")

    const val WEB_IMPORT = "web_import"
    const val SHARE = "share"
    const val COURSE_REMINDER_APPEARANCE = "course_reminder_appearance"
    const val EDIT_COURSE = "edit_course"
    const val EDIT_COURSE_ARG = "edit_course/{courseId}"

    fun editCourse(id: Long) = "edit_course/$id"

    /** 二级页面标题。 */
    fun titleOf(route: String?): String =
        when {
            route == null -> ""
            route.startsWith(EDIT_COURSE) -> if (route == EDIT_COURSE) "添加课程" else "编辑课程"
            route == CAMPUS -> "校园生活"
            route == CAMPUS_SYNC -> "登录并同步"
            route == PORTAL -> "学校登录"
            route in Service.entries.map { it.name } -> Service.valueOf(route).title
            route == WEB_IMPORT -> "教务系统导入"
            route == COURSE_REMINDER_APPEARANCE -> "通知外观"
            route == SHARE -> "课表分享"
            else -> SettingsPage.entries.firstOrNull { it.route == route }?.title.orEmpty()
        }

    /** 是否是二级页面（需要返回栏）。 */
    fun isSecondary(route: String?): Boolean =
        route != null && AppDestination.entries.none { it.route == route }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val secondary = Routes.isSecondary(currentRoute)
    val campus: CampusModel = viewModel()
    val schedule: ScheduleViewModel = viewModel()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val drawerVisible = currentRoute == AppDestination.SCHEDULE.route &&
        (drawerState.isOpen || drawerState.targetValue == DrawerValue.Open)
    val browser = currentRoute == Routes.WEB_IMPORT || currentRoute == Routes.CAMPUS_SYNC || currentRoute == Routes.PORTAL
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(currentRoute, lifecycle) {
        if (currentRoute == AppDestination.SCHEDULE.route || currentRoute == Routes.CAMPUS) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                campus.refreshDue(context)
                awaitCancellation()
            }
        }
    }
    fun portal(service: Service?, fullSync: Boolean = false) {
        campus.message = ""
        navController.navigate(if (fullSync) Routes.CAMPUS_SYNC else Routes.portal(service))
    }
    val backdrop = rememberMochiBackdrop(androidx.compose.material3.MaterialTheme.colorScheme.background)
    val tabs = remember { AppDestination.entries.map { MochiTabItem(it.label, it.icon) }.toImmutableList() }
    CompositionLocalProvider(LocalMochiBackdrop provides backdrop) {
        MergeDialog(campus) {
            if (currentRoute == Routes.PORTAL || currentRoute == Routes.WEB_IMPORT)
                navController.navigateUp()
        }
        Scaffold(
            topBar = {
                if (secondary && !browser) {
                    TopAppBar(
                        title = {
                            Text(Routes.titleOf(currentRoute), fontWeight = FontWeight.SemiBold)
                        },
                        navigationIcon = {
                            MochiIconButton(onClick = { navController.navigateUp() }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                            }
                        },
                        colors =
                            TopAppBarDefaults.topAppBarColors(
                                containerColor =
                                    androidx.compose.material3.MaterialTheme.colorScheme.surface
                            ),
                    )
                }
            },
            bottomBar = {
                if (!secondary && !drawerVisible) {
                    MochiTabBar(
                        selectedIndex = AppDestination.entries.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0),
                        items = tabs,
                        backdrop = backdrop,
                        behavior = MochiTabBarDefaults.iconOnlyBehavior(selectedLabelOnly = true),
                        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .padding(bottom = 12.dp),
                        onSelect = { index ->
                            navController.navigate(AppDestination.entries[index].route) {
                                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                    )
                }
            },
        ) { innerPadding ->
            CompositionLocalProvider(LocalTabPadding provides innerPadding) {
                NavHost(
                    navController = navController,
                    startDestination = AppDestination.SCHEDULE.route,
                    modifier = Modifier.mochiBackdropSource(backdrop)
                        .background(Brush.verticalGradient(listOf(
                            MaterialTheme.colorScheme.surface,
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = .45f),
                        )))
                        .then(if (secondary && !browser) Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).imePadding()
                            else Modifier)
                        .clipToBounds(),
                    enterTransition = {
                        fadeIn(tween(200)) + if (Routes.isSecondary(targetState.destination.route))
                            slideInHorizontally(tween(320)) { it / 4 } else scaleIn(initialScale = .97f)
                    },
                    exitTransition = { fadeOut(tween(150)) },
                    popEnterTransition = { fadeIn(tween(220)) + scaleIn(initialScale = .97f) },
                    popExitTransition = { fadeOut(tween(180)) + slideOutHorizontally(tween(260)) { it / 4 } },
                ) {
                    // ---------- 一级页面 ----------
                    composable(AppDestination.SCHEDULE.route) {
                        ScheduleScreen(
                            viewModel = schedule,
                            drawerState = drawerState,
                            campus = campus,
                            onCampus = { navController.navigate(Routes.CAMPUS) { launchSingleTop = true } },
                            onExams = { navController.navigate(Service.EXAMS.name) },
                            onAddCourse = { navController.navigate(Routes.EDIT_COURSE) },
                            onEditCourse = { id -> navController.navigate(Routes.editCourse(id)) },
                        )
                    }
                    composable(AppDestination.TODAY.route) {
                        TodayScreen(
                            campus = campus,
                            onExams = { navController.navigate(Service.EXAMS.name) },
                        )
                    }
                    composable(AppDestination.SETTINGS.route) {
                        SettingsScreen(schedule) { page ->
                            navController.navigate(page.route)
                        }
                    }
                    SettingsPage.entries.forEach { page ->
                        composable(page.route) {
                            SettingsDetail(
                                page = page,
                                schedule = schedule,
                                onNavigateToWebImport = {
                                    campus.message = ""
                                    navController.navigate(Routes.WEB_IMPORT)
                                },
                                onNavigateToShare = { navController.navigate(Routes.SHARE) },
                                onAddCourse = { navController.navigate(Routes.EDIT_COURSE) },
                                onNavigateToAppearance = { navController.navigate(Routes.COURSE_REMINDER_APPEARANCE) },
                            )
                        }
                    }

                    // ---------- 二级页面（置顶返回栏） ----------
                    composable(Routes.WEB_IMPORT) {
                        WebImportScreen(campus, Service.UPDATE) { navController.navigateUp() }
                    }
                    composable(Routes.CAMPUS_SYNC) {
                        WebImportScreen(campus, null, fullSync = true) { navController.navigateUp() }
                    }
                    composable(Routes.PORTAL) { entry ->
                        val service =
                            Service.entries.firstOrNull { it.name == entry.arguments?.getString("service") }
                        WebImportScreen(campus, service) { navController.navigateUp() }
                    }
                    composable(Routes.CAMPUS) {
                        CampusScreen(campus, null, { navController.navigate(it.name) }, ::portal)
                    }
                    Service.entries.forEach { service ->
                        composable(service.name) {
                            CampusScreen(campus, service, { navController.navigate(it.name) }, ::portal)
                        }
                    }
                    composable(Routes.SHARE) { CourseShareScreen(onDone = { navController.navigateUp() }) }
                    composable(Routes.COURSE_REMINDER_APPEARANCE) {
                        CourseReminderAppearanceScreen()
                    }
                    composable(Routes.EDIT_COURSE) {
                        EditCourseScreen(courseId = null, onDone = { navController.navigateUp() })
                    }
                    composable(
                        route = Routes.EDIT_COURSE_ARG,
                        arguments = listOf(navArgument("courseId") { type = NavType.LongType }),
                    ) { entry ->
                        EditCourseScreen(
                            courseId = entry.arguments?.getLong("courseId"),
                            onDone = { navController.navigateUp() },
                        )
                    }
                }
            }
        }
    }
}
