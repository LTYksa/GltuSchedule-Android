package com.ltyksa.gltuschedule.notification

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36], application = Application::class)
class LiveNotificationJourney {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private val id = ReminderTestNotification.NOTIFICATION_ID

    private fun proxy(): IIslandInfo {
        val service = IslandUserService()
        // No local interface: exercise the generated Proxy and Stub with real Parcels.
        val endpoint = object : android.os.Binder() {
            override fun onTransact(
                code: Int, data: android.os.Parcel, reply: android.os.Parcel?, flags: Int,
            ): Boolean = service.onTransact(code, data, reply, flags)
        }
        val proxy = IIslandInfo.Stub.asInterface(endpoint)
        assertNotSame(service, proxy)
        return proxy
    }

    @Test fun islandInfoRoundTripsThroughAidlProxy() {
        val proxy = proxy()
        assertEquals(android.os.Process.myPid(), proxy.servicePid)
        org.robolectric.shadows.ShadowSystemProperties.override("ro.mi.os.version.name", "OS3.0")
        assertEquals("OS3.0", proxy.hyperOsVersion)
        for ((value, expected) in listOf("true" to 1, "0" to 0, "" to -1)) {
            org.robolectric.shadows.ShadowSystemProperties.override("persist.sys.feature.island", value)
            assertEquals(expected, proxy.islandSupport)
        }
    }

    @Test fun remoteDispatchPublishesOnceAndRejectsExpiredRequests() {
        val now = System.currentTimeMillis()
        val course = LiveCourse(id, "款客业概述", "雁山校区2240", "08:00", now + 70_000, now + 190_000, true, true)
        val service = proxy()
        val settings = ReminderPreference.settings(context)
        SuperIslandNotification.ensureChannel(context)
        val request = SuperIslandNotification.request(context, course, CoursePhase.UPCOMING, settings)
        var posts = 0
        val publisher = IslandPublisher { params ->
            val card = SuperIslandNotification.build(
                context, Notification.Builder(context, SuperIslandNotification.CHANNEL_ID),
                course, CoursePhase.UPCOMING, params,
            )
            manager.notify(id, card)
            posts++
            true
        }
        val endpoint = object : android.os.Binder() {
            override fun onTransact(
                code: Int, data: android.os.Parcel, reply: android.os.Parcel?, flags: Int,
            ): Boolean = publisher.onTransact(code, data, reply, flags)
        }
        val callback = IIslandPublisher.Stub.asInterface(endpoint)
        assertTrue(service.dispatch(request, callback))
        assertFalse(service.dispatch(request, callback))
        assertTrue(publisher.posted)
        assertEquals(1, posts)
        val posted = manager.activeNotifications.single().notification
        assertTrue(posted.extras.getString("miui.focus.param")!!.contains(course.location))
        val late = IslandPublisher { fail("expired callback"); true }
        request.putLong("start", now - 1_000)
        assertFalse(service.dispatch(request, late))
        assertFalse(late.posted)
        manager.cancel(id)
    }

    @Test fun revokedPublisherCannotPostLateCard() {
        var active = true
        var count = 0
        val publisher = IslandPublisher {
            if (active) count++
            active
        }
        active = false
        assertFalse(publisher.publish("{}"))
        assertFalse(publisher.posted)
        assertEquals(0, count)
    }

    @Test fun noShizukuUsesLocalPublisher() = kotlinx.coroutines.runBlocking {
        val now = System.currentTimeMillis()
        val course = LiveCourse(id, "款客业概述", "雁山校区2240", "08:00", now + 70_000, now + 190_000, true)
        SuperIslandNotification.ensureChannel(context)
        IslandDispatch.send(
            context, id, Notification.Builder(context, SuperIslandNotification.CHANNEL_ID), course,
            CoursePhase.UPCOMING, course.start, ReminderPreference.settings(context),
        ).join()
        val posted = manager.activeNotifications.single().notification
        assertTrue(posted.extras.getString("miui.focus.param")!!.contains(course.name))
        manager.cancel(id)
    }

    @Test fun hyperOsPayloadIncludesTimerLocationAndActionWithoutNativeLiveStyle() {
        val now = System.currentTimeMillis()
        val course = LiveCourse(id, "款客业概述", "雁山校区2240", "08:00", now + 70_000, now + 190_000, true, true, "第3-4节", "李老师")
        SuperIslandNotification.ensureChannel(context)
        for (phase in listOf(CoursePhase.UPCOMING, CoursePhase.IN_CLASS)) {
            val notification = SuperIslandNotification.build(
                context, Notification.Builder(context, SuperIslandNotification.CHANNEL_ID).setContentTitle(course.name),
                course, phase, SuperIslandNotification.render(
                    SuperIslandNotification.request(context, course, phase, ReminderPreference.settings(context)),
                    if (phase == CoursePhase.IN_CLASS) course.start else now,
                )!!,
            )
            assertEquals(0, notification.flags and Notification.FLAG_ONGOING_EVENT)
            assertFalse(notification.extras.getBoolean("android.requestPromotedOngoing"))
            assertEquals(4, notification.extras.getBundle("miui.focus.pics")!!.size())
            val param = org.json.JSONObject(notification.extras.getString("miui.focus.param")!!).getJSONObject("param_v2")
            val body = param.getJSONObject("baseInfo").getString("content")
            val big = param.getJSONObject("param_island").getJSONObject("bigIslandArea")
            assertEquals(2, big.getInt("templateNo"))
            val left = big.getJSONObject("imageTextInfoLeft").getJSONObject("textInfo")
            if (phase == CoursePhase.IN_CLASS) {
                assertEquals("正在上课", left.getString("title"))
                assertTrue(body.endsWith("第3-4节"))
                assertTrue(body.contains(" - "))
            } else {
                assertEquals("款客业概述", left.getString("title"))
                assertEquals("第3-4节 ｜ 雁山校区2240 ｜ 李老师", body)
            }
            val hint = param.getJSONObject("hintInfo")
            assertEquals("雁山校区2240", hint.getString("subTitle"))
            assertTrue(hint.getJSONObject("actionInfo").getString("actionIntent").contains("MainActivity"))
            val deadline = if (phase == CoursePhase.IN_CLASS) course.end else course.start
            assertEquals(deadline, hint.getJSONObject("timerInfo").getLong("timerWhen"))
        }
    }

    @Test fun plainReminderDoesNotAskForPromotion() {
        val settings = ReminderPreference.settings(context).copy(
            notificationStyle = ReminderPreference.STYLE_PLAIN, preClassEnabled = true,
        )
        ReminderPreference.saveSettings(context, settings)
        ReminderTestNotification.send(context)
        val preview = manager.activeNotifications.single().notification
        assertFalse(preview.extras.getBoolean("android.requestPromotedOngoing"))
        assertFalse(preview.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertEquals(0, preview.flags and Notification.FLAG_ONGOING_EVENT)
        ReminderTestNotification.cancel(context)
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun onlyInClassEnabledStillSchedulesReminders() {
        val settings = ReminderPreference.settings(context).copy(
            preClassEnabled = false, nextDayEnabled = false, dndEnabled = false, inClassEnabled = true,
        )
        ReminderPreference.saveSettings(context, settings)
        assertTrue(ReminderPreference.isEnabled(context))
        ReminderPreference.setMasterEnabled(context, false)
        assertFalse(ReminderPreference.isEnabled(context))
    }

    @Test fun previewAndRealAlarmsShareOneNotification() {
        val settings = ReminderPreference.settings(context).copy(
            notificationStyle = ReminderPreference.STYLE_LIVE, inClassEnabled = true,
            inClassTimingMode = ReminderPreference.IN_CLASS_FULL, dndEnabled = false,
        )
        ReminderPreference.saveSettings(context, settings)
        ReminderTestNotification.send(context)
        val upcoming = manager.activeNotifications.single()
        assertEquals(id, upcoming.id)
        assertTrue(upcoming.notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))

        if (android.os.Build.VERSION.SDK_INT >= 36) {
            assertTrue(upcoming.notification.extras.getBoolean("android.requestPromotedOngoing"))
            assertTrue(upcoming.notification.hasPromotableCharacteristics())
        }
        val now = System.currentTimeMillis()
        val course = LiveCourse(id, "英语", "A201", "08:00", now - 60_000, now + 60_000, true)
        val receiver = CourseStatusReceiver()
        fun deliver(action: String) = receiver.onReceive(context, course.putInto(Intent(action)))
        deliver(ClassReminderScheduler.ACTION_CLASS_START)
        deliver(LiveCourseNotification.TICK)
        val current = manager.activeNotifications.single().notification
        assertEquals(50, current.extras.getInt(Notification.EXTRA_PROGRESS))
        if (android.os.Build.VERSION.SDK_INT >= 36) {
            assertTrue(current.hasPromotableCharacteristics())
            assertEquals(Notification.ProgressStyle::class.java.name, current.extras.getString(Notification.EXTRA_TEMPLATE))
        }
        manager.cancel(id)
        deliver(LiveCourseNotification.TICK)
        assertTrue(manager.activeNotifications.isEmpty())
        deliver(ClassReminderScheduler.ACTION_CLASS_END)
        ReminderTestNotification.cancel(context)
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun previewAlwaysShowsProgressWithoutChangingRealReminders() {
        for (enabled in listOf(false, true)) {
            val settings = ReminderPreference.settings(context).copy(
                notificationStyle = ReminderPreference.STYLE_LIVE, inClassEnabled = enabled,
                inClassTimingMode = ReminderPreference.IN_CLASS_BEFORE_END, inClassLeadMinutes = 1,
                dndEnabled = false,
            )
            ReminderPreference.saveSettings(context, settings)
            ReminderTestNotification.send(context)
            val upcoming = manager.activeNotifications.single().notification
            assertEquals("款客业概述", upcoming.extras.getString(Notification.EXTRA_TITLE))
            val start = System.currentTimeMillis() - 30_000L
            val end = start + 120_000L
            val receiver = ReminderTestReceiver()
            receiver.onReceive(context, Intent(ReminderTestNotification.ACTION_START).apply {
                putExtra(ReminderTestNotification.EXTRA_START_MILLIS, start)
                putExtra(ReminderTestNotification.EXTRA_END_MILLIS, end)
                putExtra(ReminderTestNotification.EXTRA_START_TIME, "08:00")
            })
            val preview = LiveCourse(id, "款客业概述", "雁山校区2240", "08:00", start, end, true, preview = true)
            CourseStatusReceiver().onReceive(context, preview.putInto(Intent(LiveCourseNotification.TICK)))
            val current = manager.activeNotifications.single().notification
            assertEquals("正在上课：款客业概述", current.extras.getString(Notification.EXTRA_TITLE))
            assertTrue(current.extras.getString(Notification.EXTRA_TEXT)!!.contains("雁山校区2240"))
            assertEquals(25, current.extras.getInt(Notification.EXTRA_PROGRESS))
            assertEquals(settings, ReminderPreference.settings(context))
            receiver.onReceive(context, Intent(ReminderTestNotification.ACTION_END))
            assertTrue(manager.activeNotifications.isEmpty())
        }
    }

    @Test fun realCourseHonorsDisabledAndDelayedInClassModes() {
        val settings = ReminderPreference.settings(context).copy(
            notificationStyle = ReminderPreference.STYLE_LIVE, inClassEnabled = false,
        )
        ClassReminderScheduler.ensureChannel(context)
        val start = System.currentTimeMillis() - 1_000
        val end = start + 30 * 60_000
        ReminderPreference.saveSettings(context, settings)
        LiveCourseNotification.update(context, LiveCourse(42, "英语", "A201", "08:00", start, end, true), ReminderPreference.settings(context))
        val started = manager.activeNotifications.single().notification
        if (android.os.Build.VERSION.SDK_INT >= 36) assertTrue(started.hasPromotableCharacteristics())
        assertTrue(started.timeoutAfter in 1..15_000)
        assertTrue(started.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("已上课"))
        ReminderPreference.saveSettings(context, settings.copy(
            inClassEnabled = true, inClassTimingMode = ReminderPreference.IN_CLASS_BEFORE_END, inClassLeadMinutes = 10,
        ))
        LiveCourseNotification.update(context, LiveCourse(42, "英语", "A201", "08:00", start, end, true), ReminderPreference.settings(context))
        assertTrue(manager.activeNotifications.isEmpty())
    }
}
