// GLTU 课表 App —— 课程提醒设置与本地存储
package com.ltyksa.gltuschedule.notification

import android.content.Context
import android.content.SharedPreferences

data class ReminderSettings(
    val preClassEnabled: Boolean,
    val preClassMinutes: Int,
    val preClassStartSection: Int,
    /** 0 表示不限节次。 */
    val preClassEndSection: Int,
    val nextDayEnabled: Boolean,
    val nextDayHour: Int,
    val nextDayMinute: Int,
    val inClassEnabled: Boolean,
    val inClassTimingMode: Int,
    val inClassLeadMinutes: Int,
    val dndEnabled: Boolean,
    val dndMode: Int,
    val notificationStyle: Int,
    val islandLeftMode: Int,
    val islandRightMode: Int,
    val islandAodMode: Int,
    val inClassIslandRightMode: Int,
    val liveRightMode: Int,
    val labelScope: Int,
    val labelRules: String,
    val labelOverrides: String,
    val islandNetworkPause: Boolean = true,
) {
    val enabled: Boolean get() = preClassEnabled || nextDayEnabled || inClassEnabled || dndEnabled
}

object ReminderPreference {
    private const val PREFS = "gltu_reminder_prefs"
    private const val KEY_ENABLED = "reminder_enabled"
    private const val KEY_ADVANCE = "reminder_advance_minutes"
    private const val KEY_MIGRATED = "nexio_settings_migrated_v1"

    private const val KEY_PRE_CLASS = "pre_class_enabled"
    private const val KEY_PRE_CLASS_MINUTES = "pre_class_minutes"
    private const val KEY_PRE_CLASS_START_SECTION = "pre_class_start_section"
    private const val KEY_PRE_CLASS_END_SECTION = "pre_class_end_section"
    private const val KEY_NEXT_DAY = "next_day_enabled"
    private const val KEY_NEXT_DAY_HOUR = "next_day_hour"
    private const val KEY_NEXT_DAY_MINUTE = "next_day_minute"
    private const val KEY_IN_CLASS = "in_class_enabled"
    private const val KEY_IN_CLASS_TIMING_MODE = "in_class_timing_mode"
    private const val KEY_IN_CLASS_LEAD_MINUTES = "in_class_lead_minutes"
    private const val KEY_DND = "class_dnd_enabled"
    private const val KEY_DND_MODE = "class_dnd_mode"
    private const val KEY_STYLE = "notification_style"
    private const val KEY_NETWORK_PAUSE = "island_network_pause"
    private const val KEY_ISLAND_LEFT = "island_left_mode"
    private const val KEY_ISLAND_RIGHT = "island_right_mode"
    private const val KEY_ISLAND_AOD = "island_aod_mode"
    private const val KEY_IN_CLASS_ISLAND_RIGHT = "island_in_class_right_mode"
    private const val KEY_LIVE_RIGHT = "live_right_mode"
    private const val KEY_LABEL_SCOPE = "reminder_label_scope"
    private const val KEY_LABEL_RULES = "reminder_label_rules"
    private const val KEY_LABEL_OVERRIDES = "reminder_label_overrides"

    const val MIN_MINUTES = 1
    const val MAX_MINUTES = 60
    const val DEFAULT_MINUTES = 30
    const val DEFAULT_NEXT_DAY_HOUR = 21
    const val DEFAULT_NEXT_DAY_MINUTE = 0

    const val IN_CLASS_FULL = 0
    const val IN_CLASS_BEFORE_END = 1

    const val DND_TOTAL = 0
    const val DND_SILENT = 1
    const val DND_PRIORITY = 2

    const val STYLE_PLAIN = 0
    const val STYLE_LIVE = 1
    const val STYLE_ISLAND = 2

    const val SLOT_COURSE = 0
    const val SLOT_LOCATION = 1
    const val SLOT_COUNTDOWN = 2

    const val LABEL_SCOPE_OFF = 0
    const val LABEL_SCOPE_LOCATION = 1
    const val LABEL_SCOPE_COURSE = 2
    const val LABEL_SCOPE_BOTH = 3

    internal data class LegacyMigration(
        val preClassEnabled: Boolean,
        val preClassMinutes: Int,
    )

    internal fun migrateLegacyValues(enabled: Boolean, minutesCsv: String?): LegacyMigration {
        val minutes = minutesCsv
            ?.split(',')
            ?.mapNotNull { it.trim().toIntOrNull() }
            ?.filter { it in MIN_MINUTES..MAX_MINUTES }
            .orEmpty()
        return LegacyMigration(
            preClassEnabled = enabled,
            preClassMinutes = minutes.maxOrNull() ?: DEFAULT_MINUTES,
        )
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Reads current settings after performing the idempotent legacy migration. */
    fun settings(context: Context): ReminderSettings {
        val preferences = prefs(context)
        migrateLegacySettings(context, preferences)
        return ReminderSettings(
            preClassEnabled = preferences.getBoolean(KEY_PRE_CLASS, true),
            preClassMinutes = preferences.getInt(KEY_PRE_CLASS_MINUTES, DEFAULT_MINUTES)
                .coerceIn(MIN_MINUTES, MAX_MINUTES),
            preClassStartSection = preferences.getInt(KEY_PRE_CLASS_START_SECTION, 1).coerceAtLeast(1),
            preClassEndSection = preferences.getInt(KEY_PRE_CLASS_END_SECTION, 0).coerceAtLeast(0),
            nextDayEnabled = preferences.getBoolean(KEY_NEXT_DAY, false),
            nextDayHour = preferences.getInt(KEY_NEXT_DAY_HOUR, DEFAULT_NEXT_DAY_HOUR).coerceIn(0, 23),
            nextDayMinute = preferences.getInt(KEY_NEXT_DAY_MINUTE, DEFAULT_NEXT_DAY_MINUTE).coerceIn(0, 59),
            inClassEnabled = preferences.getBoolean(KEY_IN_CLASS, false),
            inClassTimingMode = preferences.getInt(KEY_IN_CLASS_TIMING_MODE, IN_CLASS_FULL)
                .coerceIn(IN_CLASS_FULL, IN_CLASS_BEFORE_END),
            inClassLeadMinutes = preferences.getInt(KEY_IN_CLASS_LEAD_MINUTES, 10).coerceIn(0, 60),
            dndEnabled = preferences.getBoolean(KEY_DND, false),
            dndMode = preferences.getInt(KEY_DND_MODE, DND_SILENT).coerceIn(DND_TOTAL, DND_PRIORITY),
            notificationStyle = preferences.getInt(KEY_STYLE, defaultStyle(context))
                .coerceIn(STYLE_PLAIN, STYLE_ISLAND),
            islandNetworkPause = preferences.getBoolean(KEY_NETWORK_PAUSE, true),
            islandLeftMode = preferences.getInt(KEY_ISLAND_LEFT, SLOT_COURSE).coerceIn(SLOT_COURSE, SLOT_COUNTDOWN),
            islandRightMode = preferences.getInt(KEY_ISLAND_RIGHT, SLOT_COUNTDOWN).coerceIn(SLOT_COURSE, SLOT_COUNTDOWN),
            islandAodMode = preferences.getInt(KEY_ISLAND_AOD, SLOT_COURSE).coerceIn(SLOT_COURSE, SLOT_COUNTDOWN),
            inClassIslandRightMode = preferences.getInt(KEY_IN_CLASS_ISLAND_RIGHT, SLOT_COUNTDOWN)
                .coerceIn(SLOT_COURSE, SLOT_COUNTDOWN),
            liveRightMode = preferences.getInt(KEY_LIVE_RIGHT, SLOT_COUNTDOWN).coerceIn(SLOT_COURSE, SLOT_COUNTDOWN),
            labelScope = preferences.getInt(KEY_LABEL_SCOPE, LABEL_SCOPE_OFF).coerceIn(LABEL_SCOPE_OFF, LABEL_SCOPE_BOTH),
            labelRules = preferences.getString(KEY_LABEL_RULES, "").orEmpty(),
            labelOverrides = preferences.getString(KEY_LABEL_OVERRIDES, "").orEmpty(),
        )
    }

    fun saveSettings(context: Context, settings: ReminderSettings) {
        migrateLegacySettings(context, prefs(context))
        prefs(context).edit()
            .putBoolean(KEY_PRE_CLASS, settings.preClassEnabled)
            .putInt(KEY_PRE_CLASS_MINUTES, settings.preClassMinutes.coerceIn(MIN_MINUTES, MAX_MINUTES))
            .putInt(KEY_PRE_CLASS_START_SECTION, settings.preClassStartSection.coerceAtLeast(1))
            .putInt(KEY_PRE_CLASS_END_SECTION, settings.preClassEndSection.coerceAtLeast(0))
            .putBoolean(KEY_NEXT_DAY, settings.nextDayEnabled)
            .putInt(KEY_NEXT_DAY_HOUR, settings.nextDayHour.coerceIn(0, 23))
            .putInt(KEY_NEXT_DAY_MINUTE, settings.nextDayMinute.coerceIn(0, 59))
            .putBoolean(KEY_IN_CLASS, settings.inClassEnabled)
            .putInt(KEY_IN_CLASS_TIMING_MODE, settings.inClassTimingMode.coerceIn(IN_CLASS_FULL, IN_CLASS_BEFORE_END))
            .putInt(KEY_IN_CLASS_LEAD_MINUTES, settings.inClassLeadMinutes.coerceIn(0, 60))
            .putBoolean(KEY_DND, settings.dndEnabled)
            .putInt(KEY_DND_MODE, settings.dndMode.coerceIn(DND_TOTAL, DND_PRIORITY))
            .putInt(KEY_STYLE, settings.notificationStyle.coerceIn(STYLE_PLAIN, STYLE_ISLAND))
            .putBoolean(KEY_NETWORK_PAUSE, settings.islandNetworkPause)
            .putInt(KEY_ISLAND_LEFT, settings.islandLeftMode.coerceIn(SLOT_COURSE, SLOT_COUNTDOWN))
            .putInt(KEY_ISLAND_RIGHT, settings.islandRightMode.coerceIn(SLOT_COURSE, SLOT_COUNTDOWN))
            .putInt(KEY_ISLAND_AOD, settings.islandAodMode.coerceIn(SLOT_COURSE, SLOT_COUNTDOWN))
            .putInt(KEY_IN_CLASS_ISLAND_RIGHT, settings.inClassIslandRightMode.coerceIn(SLOT_COURSE, SLOT_COUNTDOWN))
            .putInt(KEY_LIVE_RIGHT, settings.liveRightMode.coerceIn(SLOT_COURSE, SLOT_COUNTDOWN))
            .putInt(KEY_LABEL_SCOPE, settings.labelScope.coerceIn(LABEL_SCOPE_OFF, LABEL_SCOPE_BOTH))
            .putString(KEY_LABEL_RULES, settings.labelRules)
            .putString(KEY_LABEL_OVERRIDES, settings.labelOverrides)
            .apply()
    }

    /** Master switch matches Nexio by toggling pre-class and next-day reminders together. */
    fun setMasterEnabled(context: Context, enabled: Boolean) {
        val current = settings(context)
        saveSettings(
            context,
            current.copy(
                preClassEnabled = enabled,
                nextDayEnabled = enabled,
                dndEnabled = current.dndEnabled && enabled,
                inClassEnabled = current.inClassEnabled && enabled,
            ),
        )
    }

    fun isEnabled(context: Context): Boolean {
        val state = settings(context)
        return state.enabled
    }

    fun setEnabled(context: Context, enabled: Boolean) = setMasterEnabled(context, enabled)

    /** Compatibility API retained for existing callers. */
    fun advanceMinutes(context: Context): List<Int> = listOf(settings(context).preClassMinutes)

    fun setAdvanceMinutes(context: Context, minutes: List<Int>) {
        val selected = minutes.filter { it in MIN_MINUTES..MAX_MINUTES }.maxOrNull() ?: DEFAULT_MINUTES
        saveSettings(context, settings(context).copy(preClassMinutes = selected))
    }

    fun describe(context: Context): String = "${settings(context).preClassMinutes} 分钟"

    private fun migrateLegacySettings(context: Context, preferences: SharedPreferences) {
        if (preferences.getBoolean(KEY_MIGRATED, false)) return
        val enabled = preferences.getBoolean(KEY_ENABLED, true)
        val legacy = migrateLegacyValues(enabled, preferences.getString(KEY_ADVANCE, null))
        preferences.edit()
            .putBoolean(KEY_PRE_CLASS, legacy.preClassEnabled)
            .putInt(KEY_PRE_CLASS_MINUTES, legacy.preClassMinutes)
            .putInt(KEY_PRE_CLASS_START_SECTION, 1)
            .putInt(KEY_PRE_CLASS_END_SECTION, 0)
            .putBoolean(KEY_NEXT_DAY, false)
            .putBoolean(KEY_IN_CLASS, false)
            .putBoolean(KEY_DND, false)
            .putInt(KEY_STYLE, defaultStyle(context))
            .putBoolean(KEY_MIGRATED, true)
            .apply()
    }

    private fun defaultStyle(context: Context): Int =
        if (SuperIslandNotification.isSupported(context)) STYLE_ISLAND else STYLE_LIVE
}
