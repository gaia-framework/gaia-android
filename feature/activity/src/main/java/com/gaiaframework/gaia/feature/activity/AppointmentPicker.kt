package com.gaiaframework.gaia.feature.activity

import com.gaiaframework.gaia.core.domain.features.ActivityFailure
import com.gaiaframework.gaia.core.domain.features.ActivityRepository
import com.gaiaframework.gaia.core.model.activity.AppointmentChoice
import com.gaiaframework.gaia.core.model.activity.AppointmentChoices
import com.gaiaframework.gaia.core.model.insights.InsightScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class CalendarResult(
    val choices: AppointmentChoices? = null,
    val failed: Boolean = false,
)

internal class AppointmentPicker(
    private val repository: ActivityRepository,
    private val scope: CoroutineScope,
    private val screen: StateFlow<ActivityState>,
    private val edit: (Draft) -> Unit,
) {
    private val mutable = MutableStateFlow<CalendarResult?>(null)
    val state = mutable.asStateFlow()
    private var request: Job? = null

    fun open() {
        if (screen.value.personalDraft() == null) return
        dismiss()
        mutable.value = CalendarResult()
        request =
            scope.launch {
                val next =
                    try {
                        CalendarResult(repository.appointments())
                    } catch (_: ActivityFailure) {
                        CalendarResult(failed = true)
                    }
                ensureActive()
                mutable.value = next.takeIf { screen.value.personalDraft() != null }
            }
    }

    fun select(choice: AppointmentChoice) {
        val state = screen.value
        val draft = state.personalDraft() ?: return
        if (mutable.value
                ?.choices
                ?.items
                ?.contains(choice) != true
        ) {
            return
        }
        dismiss()
        edit(draft.withAppointment(choice.label))
    }

    fun dismiss() {
        request?.cancel()
        request = null
        mutable.value = null
    }
}

private fun ActivityState.personalDraft(): Draft? {
    val current = draft ?: return null
    val max = capabilities?.maxSteps ?: return null
    return current.takeIf { selected == null && !busy && canDelegate && it.scope == InsightScope() && it.steps.size < max }
}

internal fun Draft.withAppointment(label: String): Draft {
    if (scope != InsightScope() || label in steps) return this
    val result = steps.toMutableList()
    // Leave all existing numbered dependencies intact, including reminders in a reviewed plan.
    val insert = if (result.lastOrNull()?.startsWith("remind ") == true) result.lastIndex else result.size
    result.add(insert, label)
    return copy(checks = result.joinToString("\n"))
}
