package com.ltyksa.gltuschedule.notification

import android.os.IBinder
import android.util.Log

/** Runs in the Shizuku process. IslandServiceClient serializes the entire Binder call. */
internal object IslandNetwork {
    private const val OEM_DENY = 9
    private const val DEFAULT = 0
    private const val DENY = 2
    private const val TAG = "CourseIsland"

    fun publish(uid: Int, notify: () -> Boolean): Boolean {
        val rule = try {
            firewallRule(uid)
        } catch (e: Exception) {
            Log.w(TAG, "XMSF network control unavailable", e)
            return notify()
        }
        return publishWithPause(rule ?: return notify(), { Thread.sleep(100) }, notify)
    }

    internal fun publishWithPause(setRule: (Int) -> Unit, pause: () -> Unit, notify: () -> Boolean): Boolean {
        try {
            setRule(DENY)
        } catch (e: Exception) {
            Log.w(TAG, "Could not pause XMSF", e)
            return notify()
        }
        try {
            val posted = notify()
            if (posted) pause()
            return posted
        } finally {
            // Finish restoration before returning to the client, which destroys this service.
            for (attempt in 1..3) {
                try {
                    setRule(DEFAULT)
                    break
                } catch (e: Exception) {
                    Log.e(TAG, "XMSF restore failed (attempt $attempt)", e)
                }
            }
        }
    }

    private fun firewallRule(uid: Int): ((Int) -> Unit)? {
        val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java).invoke(null, "connectivity") as IBinder
        val manager = Class.forName("android.net.IConnectivityManager\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
        val int = Int::class.javaPrimitiveType!!
        val set = manager.javaClass.getMethod("setUidFirewallRule", int, int, int)
        val chain = manager.javaClass.getMethod("setFirewallChainEnabled", int, Boolean::class.javaPrimitiveType)
        // Older ROMs only expose setters. Use the default rule there, as in Nexio.
        val previous = try {
            manager.javaClass.getMethod("getUidFirewallRule", int, int).invoke(manager, OEM_DENY, uid) as Int
        } catch (_: NoSuchMethodException) {
            DEFAULT
        }
        if (previous == DENY) return null
        val enabled = try {
            manager.javaClass.getMethod("getFirewallChainEnabled", int).invoke(manager, OEM_DENY) as Boolean
        } catch (_: NoSuchMethodException) {
            null
        }
        return { rule ->
            if (rule == DENY) {
                set.invoke(manager, OEM_DENY, uid, DENY)
                try {
                    if (enabled != true) chain.invoke(manager, OEM_DENY, true)
                } catch (e: Exception) {
                    set.invoke(manager, OEM_DENY, uid, previous)
                    throw e
                }
            } else {
                set.invoke(manager, OEM_DENY, uid, previous)
                if (enabled == false) chain.invoke(manager, OEM_DENY, false)
            }
        }
    }
}
