package com.gaiaframework.gaia.feature.computers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.computers.ComputerOperation
import com.gaiaframework.gaia.core.domain.computers.ComputerRepository
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.computers.Computer
import com.gaiaframework.gaia.core.model.computers.ComputerInventory
import com.gaiaframework.gaia.core.model.computers.ComputerWorkspacePage
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ComputersState(
    val inventory: ComputerInventory? = null,
    val selected: Computer? = null,
    val workspaces: ComputerWorkspacePage? = null,
    val pending: ComputerOperation? = null,
    val busy: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class ComputersViewModel @Inject constructor(private val repository: ComputerRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(ComputersState())
    val state = mutableState.asStateFlow()

    fun refresh() = runTask {
        val pending = repository.pendingOperation()
        mutableState.update { it.copy(pending = pending) }
        readInventory()
    }

    fun moreComputers() = runTask {
        val existing = state.value.inventory ?: return@runTask
        val cursor = existing.nextCursor ?: return@runTask
        val page = repository.list(cursor = cursor)
        mutableState.update { it.copy(inventory = page.copy(computers = (existing.computers + page.computers).distinctBy(Computer::id))) }
    }

    fun open(computer: Computer) = runTask { readComputer(computer.id) }

    fun moreWorkspaces() = runTask {
        val id = state.value.selected?.id ?: return@runTask
        val existing = state.value.workspaces ?: return@runTask
        val cursor = existing.nextCursor ?: return@runTask
        val page = repository.workspaces(id, cursor)
        mutableState.update { it.copy(workspaces = page.copy(workspaces = existing.workspaces + page.workspaces)) }
    }

    fun backToList() {
        if (!state.value.busy) mutableState.update { it.copy(selected = null, workspaces = null) }
    }

    fun create(name: String, profileId: String?) = runTask {
        require(name.isNotBlank())
        val computer = repository.create(name.trim(), profileId)
        readInventory()
        readComputer(computer.id)
    }

    fun setDefault(id: String?) = runTask {
        repository.setPreference(id)
        readInventory()
    }

    fun operate(computerId: String, action: String) = runTask {
        if (state.value.pending != null) return@runTask
        val operation = ComputerOperation(computerId, action, UUID.randomUUID().toString())
        repository.beginOperation(operation)
        mutableState.update { it.copy(pending = operation) }
        send(operation)
    }

    fun retryOriginal() = runTask { state.value.pending?.let { send(it) } }

    private suspend fun send(operation: ComputerOperation) {
        try {
            repository.sendPending(operation)
        } catch (error: GaiaServiceException) {
            if (error.statusCode != 409 || error.errorCode != "computer_has_workspaces") throw error

            mutableState.update {
                it.copy(
                    pending = null,
                    message = "This Computer still has active or unresolved work. Check its workspaces before trying again.",
                )
            }
            return
        }

        mutableState.update { it.copy(pending = null) }
        if (operation.action == "delete") mutableState.update { it.copy(selected = null, workspaces = null) }
        readInventory()
        state.value.selected?.id?.let { readComputer(it) }
    }

    private suspend fun readInventory() {
        val page = repository.list()
        mutableState.update { it.copy(inventory = page) }
    }

    private suspend fun readComputer(id: String) {
        val computer = repository.inspect(id)
        val workspaces = repository.workspaces(id)
        mutableState.update { it.copy(selected = computer, workspaces = workspaces) }
    }

    private fun runTask(block: suspend () -> Unit) {
        if (state.value.busy) return

        mutableState.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(message = "The Computer request could not be completed.") }
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
        }
    }
}
