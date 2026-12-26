package com.ltyksa.gltuschedule.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Bundle
import com.ltyksa.gltuschedule.R
import com.ltyksa.gltuschedule.MainActivity
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.ceil
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** HyperOS Super Island notification payload, following Nexio's MIUI focus protocol. */
internal object SuperIslandNotification {
    val testStatus = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    const val CHANNEL_ID = "course_reminder_island_v2"
    private const val CHANNEL_NAME = "课程超级岛"
    private const val BUSINESS_TAG = "course_reminder"
    private val sequence = AtomicLong(System.currentTimeMillis())

    private val clock = DateTimeFormatter.ofPattern("HH:mm")
    private fun time(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(clock)

    fun isSupported(context: Context): Boolean = try {
        val systemProperties = Class.forName("android.os.SystemProperties")
        val getBoolean = systemProperties.getMethod(
            "getBoolean",
            String::class.java,
            Boolean::class.javaPrimitiveType,
        )
        getBoolean.invoke(null, "persist.sys.feature.island", false) as Boolean
    } catch (_: Exception) {
        false
    }

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "课程开始倒计时和进行状态"
                enableVibration(true)
                setBypassDnd(true)
            },
        )
    }

    internal fun buildIslandParameters(
        courseName: String,
        location: String,
        startMillis: Long,
        endMillis: Long,
        inClass: Boolean,
        nowMillis: Long,
        settings: ReminderSettings? = null,
        openSchedule: String? = null,
        section: String = "",
        teacher: String = "",
        shortCourse: String? = null,
        shortLocation: String? = null,
    ): String {
        val reminderSettings = settings ?: defaultSettings()
        val displayCourse = shortCourse ?: ReminderLabelFormatter.course(courseName, reminderSettings)
        val displayLocation = shortLocation ?: ReminderLabelFormatter.location(location, reminderSettings)
        val started = !inClass && nowMillis >= startMillis
        val timerMillis = when {
            started -> 0L
            inClass -> endMillis
            else -> startMillis
        }
        val statusText = if (started) "已上课" else if (inClass) "课程进行中" else "即将上课"
        val body = if (inClass) {
            listOf("${time(startMillis)} - ${time(endMillis)}", section)
        } else {
            listOf(section, location, teacher)
        }.filter(String::isNotBlank).joinToString(" ｜ ")
        val leftMode = reminderSettings.islandLeftMode
        val rightMode = if (inClass) reminderSettings.inClassIslandRightMode else reminderSettings.islandRightMode
        fun slot(mode: Int, countdown: String) = when (mode) {
            ReminderPreference.SLOT_COURSE -> displayCourse
            ReminderPreference.SLOT_LOCATION -> displayLocation
            else -> countdown
        }
        val countdown = if (started) "已上课" else if (inClass) "距离下课" else "距离上课"
        val leftText = if (inClass) "正在上课" else slot(
            leftMode, if (started) countdown else "${(startMillis - nowMillis + 59_999L) / 60_000L}分",
        )
        val rightText = slot(rightMode, countdown)
        val aodText = slot(reminderSettings.islandAodMode, countdown)
        val timerInfo = JSONObject().apply {
            put("timerType", if (started) 0 else -1)
            put("timerWhen", timerMillis)
            put("timerTotal", 0L)
            put("timerSystemCurrent", if (started) 0L else nowMillis)
        }
        val deadline = if (started) minOf(startMillis + STARTED_DURATION_MS, endMillis) else timerMillis
        val counting = !started && rightMode == ReminderPreference.SLOT_COUNTDOWN
        val durationSeconds = ceil((deadline - nowMillis).coerceAtLeast(1L) / 1000.0)
            .toLong()
            .coerceAtMost(Int.MAX_VALUE.toLong())

        return JSONObject().apply {
            put("param_v2", JSONObject().apply {
                put("business", BUSINESS_TAG)
                put("protocol", 1)
                put("enableFloat", !inClass && !started)
                if (inClass || started) put("islandFirstFloat", true)
                put("updatable", true)
                put("outEffectSrc", "")
                put("reopen", "reopen")
                put("sequence", sequence.incrementAndGet())
                put("aodTitle", aodText.ifBlank { displayCourse })
                put("baseInfo", JSONObject().apply {
                    put("type", 2)
                    put("title", courseName)
                    put("content", body.ifBlank { statusText })
                    put("subTitle", "")
                    put("extraTitle", "")
                    put("specialTitle", "")
                    put("subContent", "")
                    put("picFunction", "")
                    put("showDivider", true)
                    put("showContentDivider", false)
                    put("colorTitle", "#111111")
                    put("colorTitleDark", "#ffffff")
                    put("colorContent", "#333333")
                    put("colorContentDark", "#cccccc")
                })
                put("picInfo", JSONObject().apply {
                    put("type", 1)
                    put("pic", "")
                })
                put("hintInfo", JSONObject().apply {
                    put("type", 2)
                    put("title", if (inClass || started) statusText else "")
                    put("content", if (started) "现在" else if (inClass) "距离下课" else statusText)
                    put("timerInfo", timerInfo)
                    put("subContent", "地点")
                    put("subTitle", displayLocation)
                    put("colorTitle", "#222222")
                    put("colorTitleDark", "#eeeeee")
                    put("colorSubContent", "#666666")
                    put("colorSubContentDark", "#aaaaaa")
                    put("colorSubTitle", "#222222")
                    put("colorSubTitleDark", "#eeeeee")
                    if (openSchedule != null) put("actionInfo", JSONObject().apply {
                        put("actionTitle", "查看课表")
                        put("actionIntentType", 1)
                        put("actionIntent", openSchedule)
                    })
                    put("colorContent", "#666666")
                    put("colorContentDark", "#aaaaaa")
                })
                put("param_island", JSONObject().apply {
                    put("islandProperty", 1)
                    put("islandTimeout", durationSeconds.toInt())
                    put("bigIslandArea", JSONObject().apply {
                        put("templateNo", 2)
                        put("imageTextInfoLeft", JSONObject().apply {
                            put("type", 1)
                            put("textInfo", JSONObject().apply {
                                put("title", leftText)
                                put("content", "")
                                put("showHighlightColor", false)
                                put("narrowFont", false)
                            })
                        })
                        if (counting) put("sameWidthDigitInfo", JSONObject().apply {
                            put("content", rightText)
                            put("showHighlightColor", false)
                            put("timerInfo", timerInfo)
                        })
                        put("textInfo", JSONObject().apply {
                            put("frontTitle", "")
                            put("title", if (started) "已上课" else if (counting) "" else rightText)
                            put("content", "")
                            put("showHighlightColor", false)
                            put("narrowFont", false)
                        })
                    })
                    put("smallIslandArea", JSONObject().apply {
                        put("picInfo", JSONObject().apply {
                            put("type", 1)
                            put("pic", "miui.focus.pic_small")
                            put("picDark", "miui.focus.pic_small_dark")
                        })
                    })
                })
            })
        }.toString()
    }

    // Keep label rules and all PendingIntents in the app. Only this course goes over AIDL.
    fun request(context: Context, course: LiveCourse, phase: CoursePhase, settings: ReminderSettings) = Bundle().apply {
        putString("name", course.name)
        putString("location", course.location)
        putString("shortCourse", ReminderLabelFormatter.course(course.name, settings))
        putString("shortLocation", ReminderLabelFormatter.location(course.location, settings))
        putString("section", course.section)
        putString("teacher", course.teacher)
        putLong("start", course.start)
        putLong("end", course.end)
        putString("phase", phase.name)
        putInt("left", settings.islandLeftMode)
        putInt("right", settings.islandRightMode)
        putInt("inClassRight", settings.inClassIslandRightMode)
        putInt("aod", settings.islandAodMode)
        val component = android.content.ComponentName(context, MainActivity::class.java).flattenToShortString()
        putString("open", "intent:#Intent;component=$component;launchFlags=0x14000000;end")
    }

    fun render(request: Bundle, now: Long): String? {
        val start = request.getLong("start")
        val end = request.getLong("end")
        if (end <= start || now >= end) return null
        val inClass = when (request.getString("phase")) {
            CoursePhase.UPCOMING.name -> if (now >= start) return null else false
            CoursePhase.STARTED.name -> if (now !in start until start + STARTED_DURATION_MS) return null else false
            CoursePhase.IN_CLASS.name -> if (now < start) return null else true
            else -> return null
        }
        return buildIslandParameters(
            courseName = request.getString("name") ?: return null,
            location = request.getString("location").orEmpty(),
            startMillis = start, endMillis = end, inClass = inClass, nowMillis = now,
            settings = defaultSettings().copy(
                islandLeftMode = request.getInt("left"),
                islandRightMode = request.getInt("right"),
                inClassIslandRightMode = request.getInt("inClassRight"),
                islandAodMode = request.getInt("aod"),
            ),
            shortCourse = request.getString("shortCourse"),
            shortLocation = request.getString("shortLocation"),
            section = request.getString("section").orEmpty(),
            teacher = request.getString("teacher").orEmpty(),
            openSchedule = request.getString("open"),
        )
    }

    fun build(
        context: Context,
        builder: Notification.Builder,
        course: LiveCourse,
        phase: CoursePhase,
        parameters: String,
    ): Notification {
        val icon = Icon.createWithResource(context, R.mipmap.ic_launcher)
        val pics = Bundle().apply {
            putParcelable("miui.focus.pic_app_icon", icon)
            putParcelable("miui.focus.pic_app_icon_dark", icon)
            putParcelable("miui.focus.pic_small", icon)
            putParcelable("miui.focus.pic_small_dark", icon)
        }
        val content = if (phase == CoursePhase.IN_CLASS) {
            listOf(course.location, "${time(course.end)} 下课")
        } else {
            listOf(course.section, course.location, course.teacher)
        }
        val notification = builder
            .setContentTitle("${course.name} ${course.startTime}".trim())
            .setContentText(content.filter(String::isNotBlank).joinToString(" ｜ "))
            .setSmallIcon(R.drawable.ic_course_notification)
            .setAutoCancel(true)
            .addExtras(Bundle().apply { putBundle("miui.focus.pics", pics) })
            .build()
        notification.extras.putString("miui.focus.param", parameters)
        return notification
    }

    private fun defaultSettings() = ReminderSettings(
        preClassEnabled = true,
        preClassMinutes = ReminderPreference.DEFAULT_MINUTES,
        preClassStartSection = 1,
        preClassEndSection = 0,
        nextDayEnabled = false,
        nextDayHour = ReminderPreference.DEFAULT_NEXT_DAY_HOUR,
        nextDayMinute = ReminderPreference.DEFAULT_NEXT_DAY_MINUTE,
        inClassEnabled = false,
        inClassTimingMode = ReminderPreference.IN_CLASS_FULL,
        inClassLeadMinutes = 10,
        dndEnabled = false,
        dndMode = ReminderPreference.DND_SILENT,
        notificationStyle = ReminderPreference.STYLE_ISLAND,
        islandLeftMode = ReminderPreference.SLOT_COURSE,
        islandRightMode = ReminderPreference.SLOT_COUNTDOWN,
        islandAodMode = ReminderPreference.SLOT_COURSE,
        inClassIslandRightMode = ReminderPreference.SLOT_COUNTDOWN,
        liveRightMode = ReminderPreference.SLOT_COUNTDOWN,
        labelScope = ReminderPreference.LABEL_SCOPE_OFF,
        labelRules = "",
        labelOverrides = "",
    )
}
