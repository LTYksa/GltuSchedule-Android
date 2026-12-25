package com.ltyksa.gltuschedule.notification

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Bundle
import android.os.Process
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

internal object IslandServiceClient {
    private val mutex = Mutex()

    suspend fun send(context: Context, request: Bundle, publisher: IIslandPublisher): String =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                when {
                    !ShizukuRingerController.isRunning() -> "Shizuku 未连接"
                    !ShizukuRingerController.isAuthorized() -> "Shizuku 未授权"
                    else -> dispatch(context, request, publisher)
                }
            }
        }

    private suspend fun dispatch(context: Context, request: Bundle, publisher: IIslandPublisher): String {
        val args = Shizuku.UserServiceArgs(ComponentName(context, IslandUserService::class.java))
            .daemon(false).processNameSuffix("island_info").debuggable(false).version(3)
        val ready = CompletableDeferred<IBinder?>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                ready.complete(service)
            }
            override fun onServiceDisconnected(name: ComponentName) { ready.complete(null) }
            override fun onNullBinding(name: ComponentName) { ready.complete(null) }
            override fun onBindingDied(name: ComponentName) { ready.complete(null) }
        }
        return try {
            Shizuku.bindUserService(args, connection)
            val binder = withTimeoutOrNull(3_000) { ready.await() }
                ?: return if (ready.isCompleted) "独立服务连接已断开" else "独立服务绑定超时"
            val info = IIslandInfo.Stub.asInterface(binder)
            if (info.servicePid == Process.myPid()) return "未连接到独立进程"
            if (info.dispatch(request, publisher)) "Shizuku 独立服务已生成并提交卡片"
            else "卡片未提交"
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            "独立服务发送失败（${e.javaClass.simpleName}）"
        } finally {
            runCatching { Shizuku.unbindUserService(args, connection, true) }
        }
    }
}
