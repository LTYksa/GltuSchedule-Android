package com.ltyksa.gltuschedule.notification

object ReminderLabelFormatter {
    private val buildingRules = listOf(
        "第一教学楼" to "一教",
        "第二教学楼" to "二教",
        "第三教学楼" to "三教",
        "第四教学楼" to "四教",
        "第五教学楼" to "五教",
        "第六教学楼" to "六教",
        "第七教学楼" to "七教",
        "第八教学楼" to "八教",
        "第九教学楼" to "九教",
        "第十教学楼" to "十教",
        "教学楼" to "教",
        "实验楼" to "实",
        "综合楼" to "综",
        "阶梯教室" to "阶",
        "图书馆" to "图",
    )

    fun course(raw: String, settings: ReminderSettings): String =
        format(raw, settings, isCourse = true)

    fun location(raw: String, settings: ReminderSettings): String =
        format(raw, settings, isCourse = false)

    fun slot(mode: Int, course: String, location: String, countdown: String, settings: ReminderSettings): String =
        when (mode) {
            ReminderPreference.SLOT_COURSE -> course(course, settings)
            ReminderPreference.SLOT_LOCATION -> location(location, settings)
            else -> countdown
        }

    private fun format(raw: String, settings: ReminderSettings, isCourse: Boolean): String {
        if (raw.isBlank() || settings.labelScope == ReminderPreference.LABEL_SCOPE_OFF) return raw
        val enabled = if (isCourse) {
            settings.labelScope == ReminderPreference.LABEL_SCOPE_COURSE ||
                settings.labelScope == ReminderPreference.LABEL_SCOPE_BOTH
        } else {
            settings.labelScope == ReminderPreference.LABEL_SCOPE_LOCATION ||
                settings.labelScope == ReminderPreference.LABEL_SCOPE_BOTH
        }
        if (!enabled) return raw

        val overrides = parsePairs(settings.labelOverrides)
        overrides[raw]?.let { return it }
        val rules = buildList {
            if (!isCourse) addAll(buildingRules)
            addAll(parsePairs(settings.labelRules).entries.map { it.key to it.value })
        }
        return rules.fold(raw.trim()) { value, (from, to) -> value.replace(from, to) }
    }

    private fun parsePairs(text: String): Map<String, String> = buildMap {
        text.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
            val separator = trimmed.indexOf('=')
            if (separator <= 0 || separator == trimmed.lastIndex) return@forEach
            val source = trimmed.substring(0, separator).trim()
            val result = trimmed.substring(separator + 1).trim()
            if (source.isNotEmpty() && result.isNotEmpty()) put(source, result)
        }
    }
}
