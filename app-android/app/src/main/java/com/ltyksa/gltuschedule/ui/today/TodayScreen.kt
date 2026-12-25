package com.ltyksa.gltuschedule.ui.today

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ltyksa.gltuschedule.GltuScheduleApp
import com.ltyksa.gltuschedule.campus.CampusModel
import com.ltyksa.gltuschedule.data.HolidayManager
import com.ltyksa.gltuschedule.data.SemesterStore
import com.ltyksa.gltuschedule.data.weekdayLabel
import java.time.Duration
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn

class TodayViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as GltuScheduleApp).container.scheduleRepository

    private val _today = MutableStateFlow(LocalDate.now())
    val today: StateFlow<LocalDate> = _today.asStateFlow()

    private val _firstWeekMonday = MutableStateFlow(SemesterStore.firstWeekMonday(app))
    val firstWeekMonday: StateFlow<LocalDate> = _firstWeekMonday.asStateFlow()

    val courses = repository.observeWeekCourses()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val timeSlots = repository.observeTimeSlots()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun refreshToday() {
        val context = getApplication<Application>()
        _today.value = LocalDate.now()
        _firstWeekMonday.value = SemesterStore.firstWeekMonday(context)
    }
}

@Composable
fun TodayScreen(
    campus: CampusModel,
    onExams: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as GltuScheduleApp
    val viewModel: TodayViewModel = viewModel { TodayViewModel(app) }
    val today by viewModel.today.collectAsStateWithLifecycle()
    val firstMonday by viewModel.firstWeekMonday.collectAsStateWithLifecycle()
    val courses by viewModel.courses.collectAsStateWithLifecycle()
    val slots by viewModel.timeSlots.collectAsStateWithLifecycle()
    val holidayVersion by HolidayManager.version.collectAsStateWithLifecycle()
    val exams by remember(campus.owner) { campus.exams() }
        .collectAsStateWithLifecycle(emptyList())

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshToday()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(viewModel) {
        while (true) {
            val now = java.time.ZonedDateTime.now()
            val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
            delay(Duration.between(now, nextMidnight).toMillis().coerceAtLeast(1L))
            viewModel.refreshToday()
        }
    }

    val effectiveDate = remember(today, holidayVersion) {
        HolidayManager.effectiveDate(context, today)
    }
    val coursesBlocked = remember(today, holidayVersion) {
        HolidayManager.isBlocked(context, today)
    }
    val agenda = remember(courses, exams, slots, today, firstMonday, effectiveDate, coursesBlocked) {
        buildTodayAgenda(
            courses = courses,
            exams = exams,
            slots = slots,
            today = today,
            firstWeekMonday = firstMonday,
            effectiveDate = effectiveDate,
            coursesBlocked = coursesBlocked,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Text(
            text = "${today.monthValue}月${today.dayOfMonth}日 · ${weekdayLabel(today.dayOfWeek)}",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 18.dp, bottom = 14.dp),
        )
        if (agenda.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("今天没有课程或考试", style = MaterialTheme.typography.titleMedium)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(
                    items = agenda,
                    key = ::agendaKey,
                ) { entry ->
                    TodayAgendaCard(entry, onExams)
                }
            }
        }
    }
}

@Composable
private fun TodayAgendaCard(
    entry: TodayAgendaEntry,
    onExams: () -> Unit,
) {
    val isExam = entry is TodayAgendaEntry.ExamEntry
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isExam) Modifier.clickable(onClick = onExams) else Modifier),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.width(76.dp)) {
                Text(
                    text = entry.startAt.format(clockFormatter),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                endTimeText(entry).takeIf(String::isNotBlank)?.let { endTime ->
                    Text(
                        text = endTime,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isExam) "考试" else "课程",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = titleOf(entry),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                detailOf(entry)?.let { detail ->
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private val clockFormatter = DateTimeFormatter.ofPattern("HH:mm")

private fun agendaKey(entry: TodayAgendaEntry): String = when (entry) {
    is TodayAgendaEntry.CourseEntry -> "course:${entry.course.id}:${entry.startAt}"
    is TodayAgendaEntry.ExamEntry -> "exam:${entry.exam.owner}:${entry.exam.key}"
}

private fun titleOf(entry: TodayAgendaEntry): String = when (entry) {
    is TodayAgendaEntry.CourseEntry -> entry.course.name
    is TodayAgendaEntry.ExamEntry -> entry.exam.subject
}

private fun detailOf(entry: TodayAgendaEntry): String? = when (entry) {
    is TodayAgendaEntry.CourseEntry -> entry.course.location.takeIf(String::isNotBlank)
    is TodayAgendaEntry.ExamEntry -> listOfNotNull(
        entry.exam.room.takeIf(String::isNotBlank),
        entry.exam.seat.takeIf(String::isNotBlank)?.let { "座位 $it" },
    ).joinToString(" · ").ifBlank { null }
}

private fun endTimeText(entry: TodayAgendaEntry): String = when (entry) {
    is TodayAgendaEntry.CourseEntry -> entry.endAt.format(clockFormatter)
    is TodayAgendaEntry.ExamEntry -> entry.endAt?.format(clockFormatter).orEmpty()
}
