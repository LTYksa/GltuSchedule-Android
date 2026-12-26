package com.ltyksa.gltuschedule.notification

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.Binder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** One app-owned publication per request, even if the service dies after its callback. */
internal class IslandPublisher(private val publishOnce: (String) -> Boolean) : IIslandPublisher.Stub() {
    @Volatile var posted = false
        private set

    @Synchronized
    override fun publish(focusParameters: String): Boolean {
        if (posted) return false
        val identity = Binder.clearCallingIdentity()
        try {
            posted = publishOnce(focusParameters)
            return posted
        } finally {
            Binder.restoreCallingIdentity(identity)
        }
    }
}

internal object IslandDispatch {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableMapOf<Int, Job>()

    @Synchronized
    fun cancel(courseId: Int) {
        jobs.remove(courseId)?.cancel()
    }

    @Synchronized
    fun send(
        context: Context, id: Int, builder: Notification.Builder, course: LiveCourse,
        phase: CoursePhase, deadline: Long, settings: ReminderSettings,
    ): Job {
        cancel(course.id)
        val status = SuperIslandNotification.testStatus
        if (course.preview) status.value = "正在通过 Shizuku 独立服务发送…"
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val owner = coroutineContext[Job]!!
            val manager = context.getSystemService(NotificationManager::class.java)
            val publisher = IslandPublisher { params ->
                synchronized(this@IslandDispatch) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (!owner.isActive || jobs[course.id] !== owner || remaining <= 0) {
                        false
                    } else {
                        val card = SuperIslandNotification.build(
                            context, builder.setTimeoutAfter(remaining), course, phase, params,
                        )
                        manager.notify(id, card)
                        true
                    }
                }
            }
            try {
                val request = SuperIslandNotification.request(context, course, phase, settings)
                if (settings.islandNetworkPause) {
                    runCatching { context.packageManager.getPackageUid("com.xiaomi.xmsf", 0) }
                        .getOrNull()?.let { request.putInt("xmsfUid", it) }
                }
                val route = withTimeoutOrNull(4_000) {
                    IslandServiceClient.send(context, request, publisher)
                } ?: "独立服务等待超时"
                val message = if (publisher.posted) {
                    "Shizuku 独立服务已提交，课表应用已发布。"
                } else {
                    val local = SuperIslandNotification.render(request, System.currentTimeMillis()) ?: return@launch
                    if (!publisher.publish(local)) return@launch
                    "$route，已回退到应用本地发送。"
                }
                if (course.preview) {
                    status.value = message
                    delay(900)
                    val posted = manager.activeNotifications.firstOrNull { it.id == id }?.notification
                    val result = when {
                        posted == null -> "系统通知列表中未找到测试通知。"
                        posted.extras.getString("miui.focus.param").isNullOrBlank() -> "系统未保留焦点参数。"
                        else -> "系统保留了焦点参数，是否上岛请看状态栏。"
                    }
                    status.value = "$message\n$result"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("CourseIsland", "Island delivery failed", e)
                if (course.preview) status.value = "超级岛通知异常（${e.javaClass.simpleName}）"
            }
        }
        jobs[course.id] = job
        job.invokeOnCompletion {
            synchronized(this@IslandDispatch) { jobs.remove(course.id, job) }
        }
        job.start()
        return job
    }
}
