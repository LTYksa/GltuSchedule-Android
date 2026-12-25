package com.ltyksa.gltuschedule.notification

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LiveCourseTest {
    private val start = 10_000_000L
    private val end = start + 80 * 60_000L
    private val course = LiveCourse(42, "高数", "A301", "08:20", start, end, true)

    @Test fun startedOnlyLastsFifteenSeconds() {
        assertEquals(CoursePhase.UPCOMING, course.phase(start - 1, null))
        assertEquals(CoursePhase.STARTED, course.phase(start, null))
        assertEquals(CoursePhase.STARTED, course.phase(start + 14_999, null))
        assertEquals(CoursePhase.HIDDEN, course.phase(start + 15_000, null))
        assertEquals(CoursePhase.HIDDEN, course.copy(preClass = false).phase(start, null))
    }

    @Test fun fullClassUsesActualElapsedTime() {
        assertEquals(CoursePhase.IN_CLASS, course.phase(start, start))
        assertEquals(0, course.progress(start - 1))
        assertEquals(50, course.progress((start + end) / 2))
        assertEquals(100, course.progress(end + 1))
        assertEquals(CoursePhase.HIDDEN, course.phase(end, start))
        assertEquals(CoursePhase.HIDDEN, course.copy(end = start).phase(start - 1, start))
    }

    @Test fun lateWindowNeverShowsStarted() {
        val at = end - 600_000
        assertEquals(CoursePhase.HIDDEN, course.phase(start, at))
        assertEquals(CoursePhase.HIDDEN, course.phase(at - 1, at))
        assertEquals(CoursePhase.IN_CLASS, course.copy(preClass = false).phase(at, at))
        assertEquals(CoursePhase.HIDDEN, course.phase(end, at))
    }

    @Test fun consecutiveClassesDoNotOverlap() {
        assertEquals(start - 600_000, ClassReminderScheduler.preClassTrigger(start, 10, null))
        assertEquals(start - 600_000, ClassReminderScheduler.preClassTrigger(start, 10, start - 900_000))
        assertEquals(start - 300_000, ClassReminderScheduler.preClassTrigger(start, 10, start - 300_000))
        assertEquals(start, ClassReminderScheduler.preClassTrigger(start, 10, start))
    }

    @Test fun startedIslandHasNoRunningTimer() {
        val payload = SuperIslandNotification.buildIslandParameters(
            course.name, course.location, start, end, false, start + 2_000,
        )
        val param = JSONObject(payload).getJSONObject("param_v2")
        assertFalse(param.getBoolean("enableFloat"))
        assertEquals(0, param.getJSONObject("hintInfo").getJSONObject("timerInfo").getInt("timerType"))
        val island = param.getJSONObject("param_island")
        assertEquals(13, island.getInt("islandTimeout"))
        val big = island.getJSONObject("bigIslandArea")
        assertFalse(big.has("sameWidthDigitInfo"))
        assertEquals("已上课", big.getJSONObject("textInfo").getString("title"))
    }
}
