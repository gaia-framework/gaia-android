package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository
import com.gaiaframework.gaia.core.domain.chat.TeamChange
import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AgentTeamEvent
import com.gaiaframework.gaia.core.model.GaiaServiceException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

internal data class AgentTeamViewState(
    val root: String? = null,
    val board: AgentTeam? = null,
    val creating: AgentTeamCatalog? = null,
    val events: List<AgentTeamEvent> = emptyList(),
    val error: String? = null,
    val notice: String? = null,
    val saving: Boolean = false,
    val retry: Boolean = false,
    val awaitingRefresh: Boolean = false,
) {
    val editable: Boolean get() = board?.status == "active" && !saving && !awaitingRefresh && error == null && !retry
}

internal class AgentTeamController(
    private val scope: CoroutineScope,
    private val teams: AgentTeamRepository,
) {
    private data class Command(
        val root: String,
        val change: TeamChange,
        val key: String,
    )

    private val mutable = MutableStateFlow(AgentTeamViewState())
    val state = mutable.asStateFlow()
    private val pending = mutableMapOf<String, Command>()
    private var observing: Job? = null
    private var writing: Job? = null
    private var visible = false
    private var hasPlan = true

    fun observe(
        root: String,
        planned: Boolean = true,
    ) {
        if (mutable.value.root != root) {
            val saving = writing?.isActive == true
            mutable.value = AgentTeamViewState(root = root, retry = root in pending && !saving, saving = saving)
        }
        hasPlan = planned || mutable.value.board != null
        if (hasPlan) mutable.update { it.copy(creating = null) }
        visible = true
        refresh()
    }

    fun stop() {
        visible = false
        observing?.cancel()
    }

    fun clear() {
        stop()
        writing?.cancel()
        pending.clear()
        mutable.value = AgentTeamViewState()
    }

    fun refresh() {
        observing?.cancel()
        val root = mutable.value.root ?: return
        if (!visible || mutable.value.saving) return
        observing =
            scope.launch {
                do {
                    runCatching {
                        if (!hasPlan) {
                            val catalog = teams.catalog()
                            ensureActive()
                            mutable.update { it.copy(creating = catalog, error = null) }
                            return@launch
                        }
                        val board = teams.board(root)
                        check(board.rootRunId == root)
                        val events = readActivity(board)
                        ensureActive()
                        mutable.update { it.copy(board = board, events = events, creating = null, error = null, awaitingRefresh = false) }
                    }.onFailure { error ->
                        if (error is CancellationException) throw error
                        ensureActive()
                        if ((error as? GaiaServiceException)?.statusCode in setOf(401, 403, 404)) {
                            pending.remove(root)
                            mutable.value = AgentTeamViewState(root = root, error = "Plan unavailable. Check your access.")
                            return@launch
                        }
                        mutable.update { it.copy(error = "Couldn’t refresh the plan. Reconnecting…") }
                    }
                    delay(4_000L)
                } while (mutable.value.board?.status == "active" || mutable.value.error != null)
            }
    }

    private suspend fun readActivity(board: AgentTeam): List<AgentTeamEvent> {
        val known = mutable.value.events
        val initial = known.lastOrNull()?.sequence ?: 0
        return try {
            catchUp(board, known, initial)
        } catch (error: GaiaServiceException) {
            if (initial == 0L || error.statusCode !in setOf(400, 409, 410)) throw error
            catchUp(board, emptyList(), 0)
        }
    }

    private suspend fun catchUp(
        board: AgentTeam,
        known: List<AgentTeamEvent>,
        after: Long,
    ): List<AgentTeamEvent> {
        var cursor = after
        val events = known.associateByTo(sortedMapOf()) { it.sequence }
        while (cursor < board.sequence) {
            val page = teams.events(board.rootRunId, cursor)
            page.items.filter { it.sequence in (cursor + 1)..board.sequence }.forEach { events[it.sequence] = it }
            val next = page.nextCursor ?: board.sequence
            check(next > cursor)
            cursor = next
        }
        return events.values.toList()
    }

    fun submit(change: TeamChange) {
        val current = mutable.value
        val permitted =
            if (change is TeamChange.Start) {
                !hasPlan && current.creating?.enabled == true && !current.saving && current.error == null
            } else {
                current.editable
            }
        val root = current.root ?: return
        if (!permitted || root in pending) return
        pending[root] = Command(root, change, UUID.randomUUID().toString())
        retry()
    }

    fun retry() {
        val command = pending[mutable.value.root] ?: return
        if (writing?.isActive == true) return
        observing?.cancel()
        mutable.update { it.copy(saving = true, retry = false, notice = null) }
        writing =
            scope.launch {
                runCatching {
                    teams.submit(command.root, command.change, command.key)
                    ensureActive()
                }.onSuccess {
                    pending.remove(command.root)
                    if (command.root == mutable.value.root) {
                        hasPlan = true
                        mutable.update { it.copy(creating = null, awaitingRefresh = true, notice = "Change saved.") }
                    }
                }.onFailure { error ->
                    ensureActive()
                    failed(command, error)
                }
                mutable.update { it.copy(saving = false, retry = it.root in pending) }
                refresh()
            }
    }

    private fun failed(
        command: Command,
        error: Throwable,
    ) {
        if (error is CancellationException) throw error
        val status = (error as? GaiaServiceException)?.statusCode
        if (status != null && status in 400..499 && status !in setOf(408, 429)) pending.remove(command.root)
        if (command.root != mutable.value.root) return
        val creating = command.change is TeamChange.Start
        if (creating && status == 409) {
            hasPlan = true
            mutable.update { it.copy(creating = null) }
        }
        val message = failureNotice(status, creating, (error as? GaiaServiceException)?.errorCode)
        mutable.update { it.copy(notice = message, awaitingRefresh = status == 409) }
    }

    private fun failureNotice(
        status: Int?,
        creating: Boolean,
        code: String?,
    ) = when {
        code == "team_resource_lost" -> "A resource lock expired. Review the latest attempt before trying again."
        creating && status == 409 -> "This run changed. Refreshing the plan before you continue."
        status == 409 -> "The plan changed. Review the latest decisions before trying again."
        mutable.value.root in pending -> null
        else -> "Change declined. Check the task state and permissions."
    }
}
