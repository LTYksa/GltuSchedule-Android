// GLTU 课表 App —— 应用入口
package com.ltyksa.gltuschedule

import android.app.Application
import com.ltyksa.gltuschedule.data.HolidaySync
import com.ltyksa.gltuschedule.data.SemesterStore
import com.ltyksa.gltuschedule.di.AppContainer
import com.ltyksa.gltuschedule.notification.ClassReminderScheduler
import com.ltyksa.gltuschedule.widget.WidgetDataSource
import com.ltyksa.gltuschedule.widget.WidgetDataHolder
import com.ltyksa.gltuschedule.widget.WidgetRefreshScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GltuScheduleApp : Application() {

    /** 全局依赖容器（ServiceLocator）。 */
    val container: AppContainer by lazy { AppContainer(this) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()

        // 实时通知进度广播可能冷启动进程，按需打开 Room。
        WidgetDataHolder.source = WidgetDataSource { day, monday ->
            container.widgetDataSource.load(day, monday)
        }
        ClassReminderScheduler.ensureChannel(this)
    }

    private var maintenanceStarted = false

    /** 主界面每个进程只兜底一次。开机、每日维护和课程变更有独立调度入口。 */
    @androidx.annotation.MainThread
    fun onFirstActivityStart() {
        if (maintenanceStarted) return
        maintenanceStarted = true
        appScope.launch {
            runCatching { WidgetRefreshScheduler.schedule(this@GltuScheduleApp) }
            // 1) 刷新内置作息节次表
            container.scheduleRepository.refreshTimeSlots()

            // 2) 节假日自动同步（按 shouldSync 的规则判断，失败自动回退内置数据）
            if (HolidaySync.shouldSync(this@GltuScheduleApp)) {
                runCatching { HolidaySync.sync(this@GltuScheduleApp) }
            }

            // 3) 排未来 30 天上课提醒 + 注册每日后台维护（节假日同步也在里面）
            val courses = container.scheduleRepository.getWeekCoursesSync()
            if (courses.isNotEmpty()) {
                runCatching {
                    ClassReminderScheduler.scheduleNext(
                        this@GltuScheduleApp,
                        courses,
                        SemesterStore.firstWeekMonday(this@GltuScheduleApp),
                    )
                }
            }
            ClassReminderScheduler.scheduleDailyMaintenanceAlarm(this@GltuScheduleApp)
        }
    }
}
