package com.gaiaframework.gaia.core.domain.chat

import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.TeamChoice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.UUID

data class TeamPresetChange(
    val value: AgentTeamPreset,
    val remove: Boolean = false,
)

data class TeamPresetState(
    val catalog: AgentTeamCatalog? = null,
    val saving: Boolean = false,
    val error: String? = null,
    val receipt: TeamChoice? = null,
    val generation: Long = 0,
) {
    val roleLimit get() = minOf(64, catalog?.limits?.maxTasks ?: 64)
    val available get() = catalog?.enabled == true
    val presets get() = catalog?.presets.orEmpty()

    fun presetsFor(projectId: String?) = presets.filter { it.projectId == null || it.projectId == projectId }

    fun permits(
        choice: TeamChoice?,
        projectId: String? = null,
    ) = choice == null || (available && (choice.presetId == null || presetsFor(projectId).any { it.id == choice.presetId }))
}

/** Keep the original operation key for an exact retry and apply the server receipt directly.
 * A dropped follow-up catalog read must never turn a successful creation into a second POST.
 */
class TeamPresets(
    private val repository: AgentTeamRepository?,
    private val publish: (TeamPresetState) -> Unit,
) {
    private var pending: Pair<TeamPresetChange, String>? = null
    private var state = TeamPresetState()

    private fun update(next: TeamPresetState) {
        state = next
        publish(next)
    }

    fun request(
        scope: CoroutineScope,
        change: TeamPresetChange? = null,
    ) {
        val teams = repository ?: return
        if (state.saving || (change != null && !state.available)) return
        update(state.copy(saving = true, error = null, receipt = null))
        scope.launch {
            runCatching {
                if (change == null) state.copy(catalog = teams.catalog()) else applyChange(teams, change)
            }.onSuccess { update(it.copy(saving = false)) }
                .onFailure { error ->
                    if (error is CancellationException) throw error
                    if (change == null) {
                        update(TeamPresetState(generation = state.generation))
                    } else {
                        failed(teams, error)
                    }
                }
        }
    }

    private suspend fun applyChange(
        teams: AgentTeamRepository,
        change: TeamPresetChange,
    ): TeamPresetState {
        val key = pending?.takeIf { it.first == change }?.second ?: UUID.randomUUID().toString()
        pending = change to key
        val preset = change.value
        val saved =
            if (change.remove) {
                teams.delete(preset, key)
                null
            } else {
                teams.save(preset, key)
            }
        pending = null
        val remaining = state.presets.filterNot { it.id == preset.id || it.id == saved?.id }
        return state.copy(
            catalog = state.catalog?.copy(presets = (remaining + listOfNotNull(saved)).sortedBy { it.name.lowercase() }),
            receipt = TeamChoice(saved?.id),
            generation = state.generation + 1,
        )
    }

    private suspend fun failed(
        teams: AgentTeamRepository,
        error: Throwable,
    ) {
        val code = (error as? GaiaServiceException)?.statusCode
        val message =
            when (code) {
                400, 422 -> "Check the role names and saved assistants, then try again."
                404, 409 -> "This team changed. Close the editor and check the latest roles."
                401, 403 -> "Unable to access this team. Check your sign-in."
                else -> "Save unconfirmed. Retry the same details to check the original request."
            }
        val catalog =
            when (code) {
                401, 403 -> null
                404, 409 -> runCatching { teams.catalog() }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                else -> state.catalog
            }
        update(state.copy(catalog = catalog, saving = false, error = message))
    }
}
