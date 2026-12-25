package com.ltyksa.gltuschedule.notification

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Build

/** Applies and restores the system state while one or more scheduled classes are active. */
object ClassDndController {
    private const val PREFS = "gltu_class_dnd_runtime"
    private const val KEY_ACTIVE = "active_classes"
    private const val KEY_PREVIOUS_FILTER = "previous_filter"
    private const val KEY_PREVIOUS_RINGER = "previous_ringer"
    private const val KEY_HAS_PREVIOUS = "has_previous"

    fun hasAccess(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager.isNotificationPolicyAccessGranted
    }

    fun onClassStart(context: Context, occurrenceId: Int) {
        val settings = ReminderPreference.settings(context)
        if (!settings.dndEnabled) return

        val manager = context.getSystemService(NotificationManager::class.java)
        if (settings.dndMode != ReminderPreference.DND_SILENT && !manager.isNotificationPolicyAccessGranted) {
            return
        }

        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val active = preferences.getStringSet(KEY_ACTIVE, emptySet()).orEmpty().toMutableSet()
        if (active.isEmpty()) {
            val audio = context.getSystemService(AudioManager::class.java)
            preferences.edit()
                .putInt(KEY_PREVIOUS_FILTER, manager.currentInterruptionFilter)
                .putInt(KEY_PREVIOUS_RINGER, audio.ringerMode)
                .putBoolean(KEY_HAS_PREVIOUS, true)
                .apply()
        }
        active.add(occurrenceId.toString())
        preferences.edit().putStringSet(KEY_ACTIVE, active).apply()

        runCatching {
            when (settings.dndMode) {
                ReminderPreference.DND_TOTAL -> manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
                ReminderPreference.DND_SILENT -> {
                    if (Build.VERSION.SDK_INT >= 37) {
                        ShizukuRingerController.setRingerMode(AudioManager.RINGER_MODE_SILENT)
                    } else {
                        context.getSystemService(AudioManager::class.java).ringerMode = AudioManager.RINGER_MODE_SILENT
                    }
                    if (manager.isNotificationPolicyAccessGranted) {
                        manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
                    }
                }
                ReminderPreference.DND_PRIORITY -> manager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            }
        }
    }

    fun onClassEnd(context: Context, occurrenceId: Int) {
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val active = preferences.getStringSet(KEY_ACTIVE, emptySet()).orEmpty().toMutableSet()
        active.remove(occurrenceId.toString())
        preferences.edit().putStringSet(KEY_ACTIVE, active).apply()
        if (active.isEmpty()) restore(context)
    }

    fun restore(context: Context) {
        val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!preferences.getBoolean(KEY_HAS_PREVIOUS, false)) {
            preferences.edit().putStringSet(KEY_ACTIVE, emptySet()).apply()
            return
        }

        val manager = context.getSystemService(NotificationManager::class.java)
        val audio = context.getSystemService(AudioManager::class.java)
        val previousRinger = preferences.getInt(KEY_PREVIOUS_RINGER, AudioManager.RINGER_MODE_NORMAL)
        if (Build.VERSION.SDK_INT >= 37 && ShizukuRingerController.isAuthorized()) {
            ShizukuRingerController.setRingerMode(previousRinger)
        } else {
            runCatching { audio.ringerMode = previousRinger }
        }
        if (manager.isNotificationPolicyAccessGranted) {
            runCatching {
                manager.setInterruptionFilter(
                    preferences.getInt(KEY_PREVIOUS_FILTER, NotificationManager.INTERRUPTION_FILTER_ALL),
                )
            }
        }
        preferences.edit()
            .putStringSet(KEY_ACTIVE, emptySet())
            .putBoolean(KEY_HAS_PREVIOUS, false)
            .apply()
    }
}
