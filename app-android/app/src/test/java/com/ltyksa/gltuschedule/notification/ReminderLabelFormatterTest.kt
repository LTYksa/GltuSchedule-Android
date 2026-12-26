package com.ltyksa.gltuschedule.notification

import org.junit.Assert.assertEquals
import org.junit.Test

class ReminderLabelFormatterTest {
    @Test
    fun `local location rules shorten known building names`() {
        assertEquals(
            "一教3201",
            ReminderLabelFormatter.location("第一教学楼3201", settings(ReminderPreference.LABEL_SCOPE_LOCATION)),
        )
    }

    @Test
    fun `manual overrides take precedence over local abbreviation rules`() {
        val options = settings(
            scope = ReminderPreference.LABEL_SCOPE_BOTH,
            rules = "大学英语=英语",
            overrides = "大学英语=英听说",
        )

        assertEquals("英听说", ReminderLabelFormatter.course("大学英语", options))
        assertEquals("学术英语", ReminderLabelFormatter.course("学术英语", options))
    }

    private fun settings(
        scope: Int,
        rules: String = "",
        overrides: String = "",
    ) = ReminderSettings(
        preClassEnabled = true,
        preClassMinutes = 30,
        preClassStartSection = 1,
        preClassEndSection = 0,
        nextDayEnabled = false,
        nextDayHour = 21,
        nextDayMinute = 0,
        inClassEnabled = false,
        inClassTimingMode = ReminderPreference.IN_CLASS_FULL,
        inClassLeadMinutes = 10,
        dndEnabled = false,
        dndMode = ReminderPreference.DND_SILENT,
        notificationStyle = ReminderPreference.STYLE_LIVE,
        islandLeftMode = ReminderPreference.SLOT_COURSE,
        islandRightMode = ReminderPreference.SLOT_COUNTDOWN,
        islandAodMode = ReminderPreference.SLOT_COURSE,
        inClassIslandRightMode = ReminderPreference.SLOT_COUNTDOWN,
        liveRightMode = ReminderPreference.SLOT_COUNTDOWN,
        labelScope = scope,
        labelRules = rules,
        labelOverrides = overrides,
    )
}
