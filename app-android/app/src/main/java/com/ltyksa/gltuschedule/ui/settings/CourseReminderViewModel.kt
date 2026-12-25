package com.ltyksa.gltuschedule.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ltyksa.gltuschedule.GltuScheduleApp
import com.ltyksa.gltuschedule.data.SemesterStore
import com.ltyksa.gltuschedule.notification.ClassDndController
import com.ltyksa.gltuschedule.notification.ClassReminderScheduler
import com.ltyksa.gltuschedule.notification.ReminderPreference
import com.ltyksa.gltuschedule.notification.ReminderSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class CourseReminderViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = (app as GltuScheduleApp).container.scheduleRepository
    private val _settings = MutableStateFlow(ReminderPreference.settings(app))
    val settings: StateFlow<ReminderSettings> = _settings.asStateFlow()

    fun update(transform: (ReminderSettings) -> ReminderSettings) {
        val previous = _settings.value
        val updated = transform(_settings.value)
        ReminderPreference.saveSettings(getApplication(), updated)
        _settings.value = updated
        if (previous.dndEnabled && (!updated.dndEnabled || previous.dndMode != updated.dndMode)) {
            ClassDndController.restore(getApplication())
        }
        reschedule(updated)
    }

    fun setMasterEnabled(enabled: Boolean) {
        update {
            it.copy(
                preClassEnabled = enabled,
                nextDayEnabled = enabled,
                inClassEnabled = it.inClassEnabled && enabled,
                dndEnabled = it.dndEnabled && enabled,
            )
        }
    }

    fun refresh() {
        _settings.value = ReminderPreference.settings(getApplication())
    }

    fun previewCourses() = repository.getWeekCoursesSync()

    fun rescheduleCurrentSettings() = reschedule(_settings.value)

    private fun reschedule(settings: ReminderSettings) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val context = getApplication<Application>()
                if (!settings.enabled) {
                    ClassReminderScheduler.cancelAll(context)
                    ClassDndController.restore(context)
                    return@withContext
                }
                runCatching {
                    ClassReminderScheduler.scheduleNext(
                        context,
                        repository.getWeekCoursesSync(),
                        SemesterStore.firstWeekMonday(context),
                    )
                }
            }
        }
    }
}
