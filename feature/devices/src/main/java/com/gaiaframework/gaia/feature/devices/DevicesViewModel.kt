package com.gaiaframework.gaia.feature.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.ConnectedDeviceRepository
import com.gaiaframework.gaia.core.domain.features.DeviceCommandQuery
import com.gaiaframework.gaia.core.domain.features.DeviceEventQuery
import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.model.DeviceAuditEntry
import com.gaiaframework.gaia.core.model.DeviceCommand
import com.gaiaframework.gaia.core.model.DeviceConnection
import com.gaiaframework.gaia.core.model.DeviceEnrollment
import com.gaiaframework.gaia.core.model.DeviceEvent
import com.gaiaframework.gaia.core.model.DeviceEventRule
import com.gaiaframework.gaia.core.model.RotatedDeviceCredential
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class DeviceFleetTab(
    val title: String,
) {
    Overview("Overview"),
    Devices("Devices"),
    Events("Events"),
    Commands("Commands"),
    Rules("Rules"),
    Enrollments("Enrollments"),
}

data class DeviceFilters(
    val deviceId: String = "",
    val eventType: String = "",
    val severity: String = "",
    val commandStatus: String = "",
    val commandAction: String = "",
    val enrollmentStatus: String = "",
)

data class DevicesUiState(
    val tab: DeviceFleetTab = DeviceFleetTab.Overview,
    val devices: List<ConnectedDevice> = emptyList(),
    val events: List<DeviceEvent> = emptyList(),
    val commands: List<DeviceCommand> = emptyList(),
    val rules: List<DeviceEventRule> = emptyList(),
    val enrollments: List<DeviceEnrollment> = emptyList(),
    val selectedDevice: ConnectedDevice? = null,
    val connections: List<DeviceConnection> = emptyList(),
    val audit: List<DeviceAuditEntry> = emptyList(),
    val detailLoading: Boolean = false,
    val detailError: String? = null,
    val filters: DeviceFilters = DeviceFilters(),
    val ruleEditor: DeviceRuleEditor? = null,
    val rotatedCredential: RotatedDeviceCredential? = null,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val actionKey: String? = null,
    val offset: Int = 0,
    val hasMore: Boolean = false,
    val error: String? = null,
)

sealed interface DevicesAction {
    sealed interface Local : DevicesAction

    sealed interface Load : DevicesAction

    sealed interface DeviceMutation : DevicesAction

    sealed interface RuleMutation : DevicesAction

    data class SelectTab(
        val tab: DeviceFleetTab,
    ) : Load

    data object Refresh : Load

    data object LoadMore : Load

    data class OpenDevice(
        val device: ConnectedDevice,
    ) : Load

    data class ViewDeviceEvents(
        val id: String,
    ) : Load

    data class UpdateFilters(
        val filters: DeviceFilters,
    ) : Local

    data object CloseDevice : Local

    data object ClearError : Local

    data object DismissCredential : Local

    data class Disconnect(
        val id: String,
    ) : DeviceMutation

    data class RotateCredential(
        val id: String,
    ) : DeviceMutation

    data class Revoke(
        val id: String,
    ) : DeviceMutation

    data class Delete(
        val id: String,
    ) : DeviceMutation

    data class RevokeEnrollment(
        val id: String,
    ) : DeviceMutation

    data class OpenRule(
        val rule: DeviceEventRule? = null,
        val deviceId: String? = null,
    ) : Local

    data class UpdateRule(
        val editor: DeviceRuleEditor,
    ) : Local

    data object CloseRule : Local

    data object SaveRule : RuleMutation

    data class ToggleRule(
        val rule: DeviceEventRule,
    ) : RuleMutation

    data class DeleteRule(
        val id: String,
    ) : RuleMutation
}

@HiltViewModel
class DevicesViewModel
    @Inject
    constructor(
        private val repository: ConnectedDeviceRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(DevicesUiState())
        val state = mutableState.asStateFlow()
        private var detailGeneration = 0L

        init {
            refreshAll()
        }

        fun onAction(action: DevicesAction) {
            if (mutableState.value.actionKey == "rule-save" && action.blockedDuringRuleSave) return
            when (action) {
                is DevicesAction.Local -> handleLocal(action)
                is DevicesAction.Load -> handleLoad(action)
                is DevicesAction.DeviceMutation -> handleDeviceMutation(action)
                is DevicesAction.RuleMutation -> handleRuleMutation(action)
            }
        }

        private fun handleLocal(action: DevicesAction.Local) {
            mutableState.update { state ->
                when (action) {
                    is DevicesAction.UpdateFilters -> state.copy(filters = action.filters)
                    DevicesAction.CloseDevice -> closeDeviceState(state)
                    DevicesAction.ClearError -> state.copy(error = null)
                    DevicesAction.DismissCredential -> state.copy(rotatedCredential = null)
                    is DevicesAction.OpenRule ->
                        state.copy(
                            ruleEditor = action.rule?.toEditor() ?: DeviceRuleEditor(deviceId = action.deviceId.orEmpty()),
                        )
                    is DevicesAction.UpdateRule -> state.copy(ruleEditor = action.editor)
                    DevicesAction.CloseRule -> state.copy(ruleEditor = null)
                }
            }
        }

        private fun closeDeviceState(state: DevicesUiState): DevicesUiState {
            detailGeneration += 1
            return state.copy(
                selectedDevice = null,
                connections = emptyList(),
                audit = emptyList(),
                detailLoading = false,
                detailError = null,
            )
        }

        private fun handleLoad(action: DevicesAction.Load) {
            when (action) {
                DevicesAction.Refresh -> refreshAll()
                DevicesAction.LoadMore -> loadMore()
                is DevicesAction.OpenDevice -> openDevice(action.device)
                is DevicesAction.ViewDeviceEvents -> {
                    handleLocal(DevicesAction.CloseDevice)
                    mutableState.update { it.copy(tab = DeviceFleetTab.Events, filters = DeviceFilters(deviceId = action.id), offset = 0) }
                    refreshTab(DeviceFleetTab.Events)
                }
                is DevicesAction.SelectTab -> {
                    mutableState.update { it.copy(tab = action.tab, offset = 0) }
                    refreshTab(action.tab)
                }
            }
        }

        private fun handleDeviceMutation(action: DevicesAction.DeviceMutation) {
            when (action) {
                is DevicesAction.Disconnect -> mutateDevice("disconnect-${action.id}") { repository.disconnect(action.id) }
                is DevicesAction.RotateCredential -> rotateCredential(action.id)
                is DevicesAction.Revoke -> mutateDevice("revoke-${action.id}") { repository.revoke(action.id) }
                is DevicesAction.Delete ->
                    mutateDevice("delete-${action.id}") {
                        repository.delete(action.id)
                        if (mutableState.value.selectedDevice?.id == action.id) handleLocal(DevicesAction.CloseDevice)
                    }
                is DevicesAction.RevokeEnrollment ->
                    mutateDevice("enrollment-${action.id}") {
                        repository.revokeEnrollment(action.id)
                    }
            }
        }

        private fun handleRuleMutation(action: DevicesAction.RuleMutation) {
            when (action) {
                DevicesAction.SaveRule -> saveRule()
                is DevicesAction.ToggleRule -> toggleRule(action.rule)
                is DevicesAction.DeleteRule -> mutateRule("rule-delete-${action.id}") { repository.deleteEventRule(action.id) }
            }
        }

        private fun refreshAll() {
            viewModelScope.launch {
                mutableState.update { it.copy(loading = true, error = null, offset = 0) }
                runCatching {
                    coroutineScope {
                        val devices = async { repository.devices() }
                        val events = async { repository.events(DeviceEventQuery(limit = PAGE_SIZE)) }
                        val commands = async { repository.commands(DeviceCommandQuery(limit = PAGE_SIZE)) }
                        val rules = async { repository.eventRules(limit = PAGE_SIZE) }
                        val enrollments = async { repository.enrollments(limit = PAGE_SIZE) }
                        FleetData(
                            devices = devices.await(),
                            events = events.await(),
                            commands = commands.await(),
                            rules = rules.await(),
                            enrollments = enrollments.await(),
                        )
                    }
                }.onSuccess { data ->
                    mutableState.update {
                        it.copy(
                            devices = data.devices,
                            events = data.events,
                            commands = data.commands,
                            rules = data.rules,
                            enrollments = data.enrollments,
                            loading = false,
                            hasMore = activeCount(it.tab, data) == PAGE_SIZE,
                        )
                    }
                }.onFailure(::showError)
            }
        }

        private fun refreshTab(tab: DeviceFleetTab) {
            if (tab == DeviceFleetTab.Overview || tab == DeviceFleetTab.Devices) return
            loadPage(tab, append = false)
        }

        private fun loadMore() {
            val current = mutableState.value
            if (current.loadingMore || !current.hasMore) return
            loadPage(current.tab, append = true)
        }

        private fun loadPage(
            tab: DeviceFleetTab,
            append: Boolean,
        ) {
            viewModelScope.launch {
                val state = mutableState.value
                val offset = if (append) state.offset + PAGE_SIZE else 0
                mutableState.update { it.copy(loadingMore = append, loading = !append, error = null) }
                runCatching { repository.queryPage(tab, state.filters, offset) }
                    .onSuccess { page ->
                        mutableState.update { current -> current.withPage(tab, page, offset, append) }
                    }.onFailure(::showError)
            }
        }

        private fun openDevice(selected: ConnectedDevice) {
            val id = selected.id
            val generation = ++detailGeneration
            mutableState.update {
                it.copy(selectedDevice = selected, connections = emptyList(), audit = emptyList(), detailLoading = true, detailError = null)
            }
            viewModelScope.launch {
                runCatching {
                    coroutineScope {
                        val device = async { repository.device(id) }
                        val connections = async { repository.connections(id) }
                        val audit = async { repository.audit(id) }
                        DeviceDetail(
                            device = device.await(),
                            connections = connections.await(),
                            audit = audit.await(),
                        )
                    }
                }.onSuccess { detail ->
                    if (generation != detailGeneration) return@onSuccess
                    mutableState.update {
                        it.copy(
                            selectedDevice = detail.device,
                            connections = detail.connections,
                            audit = detail.audit,
                            detailLoading = false,
                        )
                    }
                }.onFailure { error ->
                    if (generation == detailGeneration) {
                        mutableState.update {
                            it.copy(
                                detailLoading = false,
                                detailError = error.message ?: "Unable to load device details.",
                            )
                        }
                    }
                }
            }
        }

        private fun rotateCredential(id: String) {
            viewModelScope.launch {
                mutableState.update { it.copy(actionKey = "rotate-$id", error = null) }
                runCatching { repository.rotateCredential(id) }
                    .onSuccess { credential -> mutableState.update { it.copy(rotatedCredential = credential, actionKey = null) } }
                    .onFailure(::showError)
            }
        }

        private fun mutateDevice(
            key: String,
            block: suspend () -> Unit,
        ) {
            viewModelScope.launch {
                mutableState.update { it.copy(actionKey = key, error = null) }
                runCatching { block() }
                    .onSuccess {
                        mutableState.update { it.copy(actionKey = null) }
                        mutableState.value.selectedDevice?.let(::openDevice)
                        refreshAll()
                    }.onFailure(::showError)
            }
        }

        private fun saveRule() {
            if (mutableState.value.actionKey != null) return
            val editor = mutableState.value.ruleEditor ?: return
            val draft =
                runCatching { editor.toDraft(mutableState.value.devices) }.getOrElse { error ->
                    mutableState.update { it.copy(ruleEditor = editor.copy(error = error.message)) }
                    return
                }
            mutableState.update { it.copy(actionKey = "rule-save", error = null) }
            viewModelScope.launch {
                runCatching { repository.saveEventRule(editor.id, draft) }
                    .onSuccess {
                        mutableState.update { state -> state.copy(ruleEditor = null, actionKey = null) }
                        refreshAll()
                    }.onFailure { error ->
                        mutableState.update { state ->
                            state.copy(actionKey = null, ruleEditor = state.ruleEditor?.copy(error = error.message))
                        }
                    }
            }
        }

        private fun toggleRule(rule: DeviceEventRule) {
            val draft = rule.toDraft(enabled = !rule.enabled)
            mutateRule("rule-toggle-${rule.id}") { repository.saveEventRule(rule.id, draft) }
        }

        private fun mutateRule(
            key: String,
            block: suspend () -> Unit,
        ) {
            viewModelScope.launch {
                mutableState.update { it.copy(actionKey = key, error = null) }
                runCatching { block() }
                    .onSuccess {
                        mutableState.update { it.copy(actionKey = null) }
                        refreshAll()
                    }.onFailure(::showError)
            }
        }

        private fun showError(error: Throwable) {
            mutableState.update {
                it.copy(
                    loading = false,
                    loadingMore = false,
                    actionKey = null,
                    error = error.message ?: "The connected-device request failed.",
                )
            }
        }
    }

private data class FleetData(
    val devices: List<ConnectedDevice>,
    val events: List<DeviceEvent>,
    val commands: List<DeviceCommand>,
    val rules: List<DeviceEventRule>,
    val enrollments: List<DeviceEnrollment>,
)

private data class DeviceDetail(
    val device: ConnectedDevice,
    val connections: List<DeviceConnection>,
    val audit: List<DeviceAuditEntry>,
)

private fun activeCount(
    tab: DeviceFleetTab,
    data: FleetData,
): Int =
    when (tab) {
        DeviceFleetTab.Events -> data.events.size
        DeviceFleetTab.Commands -> data.commands.size
        DeviceFleetTab.Rules -> data.rules.size
        DeviceFleetTab.Enrollments -> data.enrollments.size
        DeviceFleetTab.Overview, DeviceFleetTab.Devices -> data.devices.size
    }

private suspend fun ConnectedDeviceRepository.queryPage(
    tab: DeviceFleetTab,
    filters: DeviceFilters,
    offset: Int,
): List<Any> =
    when (tab) {
        DeviceFleetTab.Events ->
            events(
                DeviceEventQuery(
                    deviceId = filters.deviceId.nonBlank(),
                    eventType = filters.eventType.nonBlank(),
                    severity = filters.severity.nonBlank(),
                    limit = PAGE_SIZE,
                    offset = offset,
                ),
            )
        DeviceFleetTab.Commands ->
            commands(
                DeviceCommandQuery(
                    deviceId = filters.deviceId.nonBlank(),
                    status = filters.commandStatus.nonBlank(),
                    action = filters.commandAction.nonBlank(),
                    limit = PAGE_SIZE,
                    offset = offset,
                ),
            )
        DeviceFleetTab.Rules ->
            eventRules(
                deviceId = filters.deviceId.nonBlank(),
                eventType = filters.eventType.nonBlank(),
                limit = PAGE_SIZE,
                offset = offset,
            )
        DeviceFleetTab.Enrollments -> enrollments(filters.enrollmentStatus.nonBlank(), PAGE_SIZE, offset)
        DeviceFleetTab.Overview, DeviceFleetTab.Devices -> emptyList()
    }

private fun DevicesUiState.withPage(
    tab: DeviceFleetTab,
    page: List<Any>,
    offset: Int,
    append: Boolean,
): DevicesUiState {
    val updated =
        when (tab) {
            DeviceFleetTab.Events -> copy(events = events.merge(page.filterIsInstance<DeviceEvent>(), append))
            DeviceFleetTab.Commands -> copy(commands = commands.merge(page.filterIsInstance<DeviceCommand>(), append))
            DeviceFleetTab.Rules -> copy(rules = rules.merge(page.filterIsInstance<DeviceEventRule>(), append))
            DeviceFleetTab.Enrollments -> copy(enrollments = enrollments.merge(page.filterIsInstance<DeviceEnrollment>(), append))
            DeviceFleetTab.Overview, DeviceFleetTab.Devices -> this
        }
    return updated.copy(loading = false, loadingMore = false, offset = offset, hasMore = page.size == PAGE_SIZE)
}

private fun String.nonBlank(): String? = trim().takeIf(String::isNotEmpty)

private fun <T> List<T>.merge(
    values: List<T>,
    append: Boolean,
): List<T> = if (append) this + values else values

private const val PAGE_SIZE = 50

private val DevicesAction.Local.isRuleEdit: Boolean get() =
    this is DevicesAction.OpenRule || this is DevicesAction.UpdateRule || this == DevicesAction.CloseRule

private val DevicesAction.blockedDuringRuleSave: Boolean get() = this is DevicesAction.Local && isRuleEdit
