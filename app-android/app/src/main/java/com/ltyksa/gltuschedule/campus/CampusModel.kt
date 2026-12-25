package com.ltyksa.gltuschedule.campus

import android.app.Application
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.ltyksa.gltuschedule.data.SemesterStore
import com.ltyksa.gltuschedule.database.AppDatabase
import com.ltyksa.gltuschedule.database.mapper.*
import com.ltyksa.gltuschedule.notification.ClassReminderScheduler
import com.ltyksa.gltuschedule.widget.ScheduleWidgetProvider
import java.io.File
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class Review(val plan: Merge, val result: PortalResult, val url: String, val owner: String)

class CampusModel(private val app: Application) : AndroidViewModel(app) {
    private val db = AppDatabase.getInstance(app)
    private val dao = db.campusDao()
    private val prefs = app.getSharedPreferences("campus", 0)
    var owner by mutableStateOf(prefs.getString("owner", "local")!!)
        private set

    var status by mutableStateOf(prefs.getString("status", "尚未同步")!!)
        private set

    var interval by mutableIntStateOf(prefs.getInt("$owner.hours", 0))
        private set

    var bound by mutableStateOf(prefs.getBoolean("bound", false))
        private set

    var busy by mutableStateOf(false)
    var review by mutableStateOf<Review?>(null)
    var reviewDecision by mutableStateOf<Boolean?>(null)
    var message by mutableStateOf("")
    var diagnostics by mutableStateOf<String?>(null)
    var debug by mutableStateOf(false)
    var lastUpdate by mutableStateOf(prefs.getString("$owner.last", "尚未更新")!!)
    var syncState by mutableStateOf(CampusSyncState.Idle)
        private set
    var debugFile by mutableStateOf<File?>(null)
        private set

    fun exams() = dao.exams(owner)

    fun grades() = dao.grades(owner)

    fun targets() = dao.targets(owner)

    init {
        viewModelScope.launch {
            snapshotFlow { owner }
                .collectLatest { profile ->
                    dao.exams(profile).collect { list ->
                        withContext(Dispatchers.IO) {
                            runCatching { ExamAlarm.schedule(app, list) }
                        }
                    }
                }
        }
    }

    fun edit(exam: Exam) {
        if (exam.owner != owner) return
        viewModelScope.launch { dao.putExams(listOf(exam.copy(edited = true))) }
    }

    fun setFrequency(hours: Int) {
        interval = hours
        prefs.edit().putInt("$owner.hours", hours).apply()
    }

    fun bookmark(service: Service) = prefs.getString("$owner.${service.name}", null)

    fun saveServiceBookmark(service: Service, url: String): Boolean {
        if (!schoolUrl(url)) return false
        val parsed = Uri.parse(url)
        val clean = parsed.buildUpon().clearQuery().apply {
            listOf("gnmkdm", "layout").forEach { key ->
                parsed.getQueryParameter(key)
                    ?.takeIf { it.matches(Regex("[a-zA-Z0-9_]{1,25}")) }
                    ?.let { appendQueryParameter(key, it) }
            }
        }.build().toString()
        prefs.edit().putString("$owner.${service.name}", clean).apply()
        return true
    }

    fun due(force: Boolean = false): Boolean {
        val now = System.currentTimeMillis()
        if (
            !bound ||
                busy ||
                (!force && interval <= 0) ||
                review != null ||
                (!force && now - prefs.getLong("$owner.checked", 0) < interval * 3600000L)
        )
            return false
        if (!force) prefs.edit().putLong("$owner.checked", now).apply()
        return true
    }

    fun portalEntry(): String? = prefs.getString("$owner.portal", null)?.takeIf(::schoolUrl)

    fun beginSync(authenticating: Boolean) {
        syncState = CampusSyncState(
            active = true,
            authenticating = authenticating,
            message = if (authenticating) "等待学校登录" else "准备同步",
        )
    }

    fun updateSync(value: CampusSyncState) {
        syncState = value
    }

    fun finishSync(message: String, debugJson: String? = null) {
        syncState = syncState.copy(
            active = false,
            authenticating = false,
            current = null,
            progress = 1f,
            message = message,
            debugJson = debugJson,
        )
    }

    fun publishDebugFile(file: File?) {
        debugFile = file
    }

    private fun saveStatus(value: String) {
        status = value
        prefs.edit().putString("status", value).apply()
    }

    fun signOut() {
        if (busy) return
        busy = true
        CookieManager.getInstance().removeAllCookies { busy = false }
        WebStorage.getInstance().deleteAllData()
        owner = "local"
        bound = false
        interval = 0
        lastUpdate = "尚未更新"
        review = null
        reviewDecision = null
        message = ""
        syncState = CampusSyncState.Idle
        debugFile = null
        prefs.edit().remove("owner").remove("bound").apply()
        saveStatus("已退出学校账号")
    }

    fun matches(student: String): Boolean = student.isNotBlank() && profile(student) == owner

    private fun profile(student: String) =
        MessageDigest.getInstance("SHA-256").digest(student.trim().toByteArray()).joinToString("") {
            "%02x".format(it)
        }

    fun bind(student: String) {
        require(student.matches(Regex("[a-zA-Z0-9_-]{5,32}")))
        owner = profile(student)
        bound = true
        interval = prefs.getInt("$owner.hours", 0)
        lastUpdate = prefs.getString("$owner.last", "尚未更新")!!
        prefs.edit().putString("owner", owner).putBoolean("bound", true).apply()
        saveStatus("已关联 · 尾号 ${student.takeLast(3)}")
    }

    fun expired() {
        bound = false
        prefs.edit().putBoolean("bound", false).apply()
        saveStatus("请重新登录学校账号")
    }

    fun updateStatus(reason: String) {
        lastUpdate = reason
        prefs.edit().putString("$owner.last", lastUpdate).apply()
    }

    fun savePortalEntry(url: String) {
        if (!schoolUrl(url)) return
        val parsed = Uri.parse(url)
        val clean = parsed.buildUpon().clearQuery().apply {
            listOf("gnmkdm", "layout").forEach { key ->
                parsed.getQueryParameter(key)
                    ?.takeIf { it.matches(Regex("[a-zA-Z0-9_]{1,25}")) }
                    ?.let { appendQueryParameter(key, it) }
            }
        }.build().toString()
        prefs.edit().putString("$owner.portal", clean).apply()
    }

    suspend fun receive(
        result: PortalResult,
        service: Service,
        url: String,
        auto: Boolean,
    ) {
        val account = owner
        if (service == Service.UPDATE) {
            val plan =
                withContext(Dispatchers.IO) {
                    db.withTransaction {
                        mergeTimetable(
                            "$account/${result.term}",
                            db.courseDao().getAllSync().map { it.toDomain() },
                            dao.links(),
                            result.courses,
                        )
                    }
                }
            val request = Review(plan, result, url, account)
            if (
                auto &&
                    !plan.requiresReview &&
                    result.term.isNotBlank() &&
                    result.term == SemesterStore.semesterName(app)
            ) {
                applyMerge(request, emptySet(), null)
            } else {
                review = request
                reviewDecision = null
                if (auto) updateStatus("发现变动，等待确认")
            }
            return
        }
        db.withTransaction {
            when (service) {
                Service.EXAMS -> {
                    val edited = dao.allExams(account).filter { it.edited }.map { it.key }.toSet()
                    dao.removeSyncedExams(account, result.term)
                    dao.putExams(result.exams.filterNot { it.key in edited })
                }
                Service.GRADES -> {
                    dao.removeGrades(account, result.grades.map { it.term }.distinct())
                    dao.putGrades(result.grades)
                }
                Service.CREDITS -> {
                    dao.removeTargets(account)
                    dao.putTargets(result.targets)
                }
                else -> error("未知服务")
            }
        }
        saveBookmark(service, url)
        message = "${service.title}已刷新"
    }

    private fun saveBookmark(service: Service, url: String) {
        val key = "$owner.${service.name}"
        prefs.edit().putString(key, url.takeIf { it.isNotBlank() }).apply()
    }

    fun confirm(useSchool: Set<Int>, week: Int, onDone: () -> Unit) {
        val request = review ?: return
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                applyMerge(request, useSchool, week)
                reviewDecision = true
                onDone()
            } catch (_: Exception) {
                reviewDecision = false
                message = "无法合并，课表可能已修改。请重新读取。"
            } finally {
                review = null
                busy = false
            }
        }
    }

    fun cancelReview() {
        if (!busy) {
            reviewDecision = false
            review = null
        }
    }

    private suspend fun applyMerge(r: Review, useSchool: Set<Int>, week: Int?) {
        val plan = r.plan
        check(owner == r.owner)
        db.withTransaction {
            val courses = db.courseDao()
            check(
                plan.before == courses.getAllSync().map { it.toDomain() } &&
                    plan.links == dao.links()
            )
            plan.changes.forEachIndexed { index, change ->
                val link = change.link
                val incoming = change.remote
                if (change.conflict && index !in useSchool) {
                    // 选择保留本地时，只推进已关联课程的比较基准。
                    if (link != null) {
                        if (incoming == null) dao.unlink(link.courseId)
                        else dao.putLinks(listOf(incoming.asLink(link.courseId, plan.scope)))
                    }
                    return@forEachIndexed
                }
                if (link != null) dao.unlink(link.courseId)
                if (incoming == null) {
                    change.local?.let { courses.deleteById(it.id) }
                } else {
                    val id = courses.upsert(incoming.copy(id = change.local?.id ?: 0).toEntity())
                    dao.putLinks(listOf(incoming.asLink(id, plan.scope)))
                }
            }
        }
        if (week != null) {
            val monday = LocalDate.now().with(DayOfWeek.MONDAY).minusWeeks(week - 1L)
            val start =
                if (monday == SemesterStore.firstWeekMonday(app)) SemesterStore.startDateRaw(app)
                else monday
            SemesterStore.save(
                app,
                start,
                r.result.term.ifBlank { SemesterStore.semesterName(app) },
            )
        }
        saveBookmark(Service.UPDATE, r.url)
        prefs.edit().putLong("$owner.checked", System.currentTimeMillis()).apply()
        updateStatus(LocalDateTime.now().toString().take(16).replace('T', ' ') + " · 已同步")
        message = "课表已更新"
        withContext(Dispatchers.IO) {
            runCatching {
                ClassReminderScheduler.scheduleNext(
                    app,
                    db.courseDao().getAllSync().map { it.toDomain() },
                    SemesterStore.firstWeekMonday(app),
                )
            }
            runCatching { ScheduleWidgetProvider.refreshAll(app) }
        }
    }
}
