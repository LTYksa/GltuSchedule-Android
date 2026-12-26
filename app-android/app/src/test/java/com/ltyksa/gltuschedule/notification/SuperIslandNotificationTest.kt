package com.ltyksa.gltuschedule.notification

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SuperIslandNotificationTest {

    @Test
    fun `upcoming payload counts down to course start`() {
        val start = 1_800_000_000_000L
        val end = start + 50 * 60_000L
        val payload = payload(inClass = false, start = start, end = end)
        val param = payload.getJSONObject("param_v2")
        val island = param.getJSONObject("param_island")
        val timer = param.getJSONObject("hintInfo").getJSONObject("timerInfo")

        assertEquals(1, island.getInt("islandProperty"))
        assertEquals(start, timer.getLong("timerWhen"))
        assertTrue(param.getBoolean("updatable"))
    }

    @Test
    fun `in-class payload counts down to course end`() {
        val start = 1_800_000_000_000L
        val end = start + 50 * 60_000L
        val payload = payload(inClass = true, start = start, end = end)
        val param = payload.getJSONObject("param_v2")
        val timer = param.getJSONObject("hintInfo").getJSONObject("timerInfo")

        assertEquals(end, timer.getLong("timerWhen"))
        assertEquals("课程进行中", param.getJSONObject("hintInfo").getString("title"))
    }

    private fun payload(inClass: Boolean, start: Long, end: Long) = JSONObject(
        SuperIslandNotification.buildIslandParameters(
            courseName = "高等数学",
            location = "教室 3201",
            startMillis = start,
            endMillis = end,
            inClass = inClass,
            nowMillis = start - 10 * 60_000L,
        ),
    )
}
