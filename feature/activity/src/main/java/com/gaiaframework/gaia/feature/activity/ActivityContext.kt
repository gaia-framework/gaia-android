package com.gaiaframework.gaia.feature.activity

import com.gaiaframework.gaia.core.domain.features.ActivityFailure
import com.gaiaframework.gaia.core.domain.features.ActivityRepository
import com.gaiaframework.gaia.core.model.activity.ActivitySelection
import com.gaiaframework.gaia.core.model.activity.Assignment
import com.gaiaframework.gaia.core.model.activity.AssignmentReference
import com.gaiaframework.gaia.core.model.activity.AssignmentStep
import com.gaiaframework.gaia.core.model.activity.SelectionSignal
import com.gaiaframework.gaia.core.model.activity.gitHubSelection
import com.gaiaframework.gaia.core.model.insights.InsightScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.util.UUID

data class ActivityInput(
    val scope: InsightScope = InsightScope(),
    val objective: String = "",
    val steps: List<String> = emptyList(),
    val goalId: String? = null,
    val sharedUrl: String? = null,
)

internal data class SelectionState(
    val selection: ActivitySelection? = null,
    val busy: Boolean = false,
    val error: String? = null,
)

private fun ActivityState.selectionScope(): InsightScope? = assignment?.item?.scope ?: draft?.scope

internal val Assignment.replaceable get() = item.status == "paused" && steps.none { it.authorizedAt != null }

internal val AssignmentStep.line: String
    get() {
        val required = dependsOn ?: return label
        val prefix = "after ${required.joinToString(",").ifEmpty { "none" }}: "
        return if (label.startsWith(prefix)) label else prefix + label
    }

internal fun Assignment.revised() =
    Draft(
        scope = item.scope,
        objective = objective,
        checks = steps.joinToString("\n") { it.line },
        goalId = goalId,
        replaces = AssignmentReference(item.sourceId, item.revision),
        changeLimit = item.changeLimit?.let { (it - (item.changesUsed ?: 0)).coerceAtLeast(0) },
    )

internal class ActivityContext(
    private val repository: ActivityRepository,
    private val scope: CoroutineScope,
    private val screen: MutableStateFlow<ActivityState>,
    private val onDraft: (Draft) -> Unit,
) {
    private val mutable = MutableStateFlow(SelectionState())
    val state = mutable.asStateFlow()
    private val device = UUID.randomUUID().toString()
    private var sequence = 0L
    private var operation: Job? = null

    fun select(link: String? = null) {
        val current = screen.value
        if (!current.canAct || current.capabilities?.context != true || mutable.value.busy) return
        val destination = current.selectionScope() ?: return
        val reference = current.assignment?.item?.let { AssignmentReference(it.sourceId, it.revision) }
        val url = link?.let(::gitHubSelection)
        if ((url == null) == (reference == null)) return
        val signal = SelectionSignal(destination, device, ++sequence, Instant.now().toString(), reference, url)
        mutable.value = SelectionState(busy = true)
        operation =
            scope.launch {
                try {
                    val preview = repository.select(signal)
                    mutable.value = SelectionState(preview)
                    val remaining = Duration.between(Instant.now(), Instant.parse(preview.expiresAt)).toMillis()
                    delay(remaining.coerceIn(0, 60_000))
                    mutable.value = SelectionState(error = "This selection expired. Select it again.")
                } catch (_: ActivityFailure) {
                    mutable.value = SelectionState(error = "Could not verify this selection. Check access and refresh.")
                } catch (_: java.time.format.DateTimeParseException) {
                    mutable.value = SelectionState(error = "Invalid expiry. Select the source again.")
                }
            }
    }

    fun resolve() {
        val selected = state.value.selection ?: return
        if (state.value.busy) return
        operation?.cancel()
        mutable.value = state.value.copy(busy = true)
        operation =
            scope.launch {
                try {
                    val result = repository.resolve(selected)
                    val current = screen.value
                    val base = current.draft ?: Draft(selected.scope)
                    if (!current.canAct || current.capabilities?.context != true || base.scope != selected.scope) {
                        mutable.value = SelectionState(error = "Activity changed. Verify the source again.")
                        return@launch
                    }
                    mutable.value = SelectionState()
                    onDraft(
                        base.copy(
                            objective = result.objective ?: base.objective,
                            checks = (base.steps + result.steps).distinct().joinToString("\n"),
                        ),
                    )
                } catch (_: ActivityFailure) {
                    mutable.value = SelectionState(error = "The source changed or expired. Select it again.")
                }
            }
    }

    fun clear() {
        operation?.cancel()
        val selected = mutable.value.selection
        mutable.value = SelectionState()
        screen.update { it.copy(shared = null) }
        if (selected != null) {
            scope.launch {
                try {
                    repository.clear(selected)
                } catch (_: ActivityFailure) {
                    // The local receipt is gone. The server expires unreachable receipts after at most a minute.
                }
            }
        }
    }
}
