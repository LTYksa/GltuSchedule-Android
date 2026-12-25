package com.ltyksa.gltuschedule.notification

import android.os.Process
import androidx.annotation.Keep
import kotlin.system.exitProcess

/** Created by Shizuku in a separate process, not exported as an Android Service. */
@Keep
class IslandUserService : IIslandInfo.Stub() {
    override fun getServicePid(): Int = Process.myPid()

    override fun getIslandSupport(): Int = when (property("persist.sys.feature.island").lowercase()) {
        "1", "true", "on", "yes", "y" -> 1
        "0", "false", "off", "no", "n" -> 0
        else -> -1
    }

    override fun getHyperOsVersion(): String = property("ro.mi.os.version.name")

    private fun property(key: String): String = Class.forName("android.os.SystemProperties")
        .getMethod("get", String::class.java).invoke(null, key) as String

    override fun dispatch(request: android.os.Bundle, publisher: IIslandPublisher): Boolean {
        val params = SuperIslandNotification.render(request, System.currentTimeMillis()) ?: return false
        val uid = request.getInt("xmsfUid", -1)
        if (uid < 10000) return publisher.publish(params)
        return IslandNetwork.publish(uid) { publisher.publish(params) }
    }

    override fun destroy() {
        // Only the dedicated shell/root process may exit here.
        if (Process.myUid() == 2000 || Process.myUid() == 0) exitProcess(0)
    }
}
