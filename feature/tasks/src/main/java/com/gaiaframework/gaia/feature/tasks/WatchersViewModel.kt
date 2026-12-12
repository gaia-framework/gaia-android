package com.gaiaframework.gaia.feature.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.features.ConnectedDeviceRepository
import com.gaiaframework.gaia.core.domain.features.ImageCatalogRepository
import com.gaiaframework.gaia.core.domain.features.WatcherRepository
import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.model.ToolFunction
import com.gaiaframework.gaia.core.model.Watcher
import com.gaiaframework.gaia.core.model.WatcherCheck
import com.gaiaframework.gaia.core.model.watcherText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject

data class WatcherDraft(
    val name: String = "",
    val instruction: String = "",
    val event: Boolean = false,
    val source: String = "",
    val arguments: String = "{}",
    val device: String = "",
    val stream: String = "",
    val seconds: String = "300",
    val ongoing: Boolean = true,
    val settings: WatcherSettings = WatcherSettings(),
) {
    companion object {
        fun from(item: Watcher) =
            WatcherDraft(
                item.name,
                item.instruction,
                item.kind == "device_event",
                item.observe.watcherText("function") ?: item.observe.watcherText("eventType").orEmpty(),
                item.observe["arguments"]?.toString() ?: "{}",
                item.observe.watcherText("deviceId").orEmpty(),
                item.observe.watcherText("streamKey").orEmpty(),
                item.schedule?.watcherText("intervalSeconds").orEmpty(),
                item.repeat == "ongoing",
                WatcherSettings.from(item),
            )
    }

    private val repeatMode get() = if (ongoing) "ongoing" else "once"

    fun body(original: Watcher?) =
        buildJsonObject {
            val before = original?.let { from(it) }
            settings.patch(before?.settings, original == null).forEach { (key, value) -> put(key, value) }
            require(instruction.isNotBlank()) { "Enter the condition GAIA should watch." }
            if (name.trim() != before?.name.orEmpty()) {
                require(name.isNotBlank()) { "Enter a name to replace the current watcher name." }
                put("name", name.trim())
            }
            if (instruction != before?.instruction) put("instruction", instruction.trim())
            if (repeatMode != original?.repeat) put("repeat", repeatMode)
            val observation = observation()
            if (observation != before?.observation()) put("observe", observation)
            if (intervalChanged(before)) put("schedule", intervalSchedule())
        }

    private fun observation() =
        buildJsonObject {
            require(source.isNotBlank()) { "Enter an event or function name." }
            if (event) {
                require(device.isNotBlank()) { "Enter the device ID." }
                put("kind", "device_event")
                put("deviceId", device.trim())
                put("eventType", source.trim())
                if (stream.isNotBlank()) put("streamKey", stream.trim())
            } else {
                put("kind", "tool")
                put("function", source.trim())
                val values =
                    runCatching { Json.parseToJsonElement(arguments).jsonObject }
                        .getOrElse { throw IllegalArgumentException("Enter a JSON object for function arguments.") }
                put("arguments", values)
            }
        }

    private fun intervalChanged(before: WatcherDraft?): Boolean {
        if (settings.cron.isNotBlank()) return false
        if (before == null) return !(event && seconds.isBlank())
        return before.settings.cron.isNotBlank() || seconds != before.seconds || event != before.event
    }

    private fun intervalSchedule() =
        if (event && seconds.isBlank()) {
            JsonNull
        } else {
            val interval = seconds.toIntOrNull()
            require(interval != null && interval > 0) { "Enter a positive interval in seconds." }
            buildJsonObject { put("intervalSeconds", interval) }
        }
}

data class WatchersState(
    val functions: List<ToolFunction> = emptyList(),
    val devices: List<ConnectedDevice> = emptyList(),
    val catalogError: String? = null,
    val items: List<Watcher> = emptyList(),
    val selected: Watcher? = null,
    val checks: List<WatcherCheck> = emptyList(),
    val loading: Boolean = true,
    val checking: Boolean = false,
    val historyError: String? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val editor: WatcherDraft? = null,
    val original: Watcher? = null,
    val watchingAgain: Boolean = false,
    val creations: Int = 0,
)

@HiltViewModel
class WatchersViewModel
    @Inject
    constructor(
        private val repository: WatcherRepository,
        private val catalog: ImageCatalogRepository,
        private val devices: ConnectedDeviceRepository,
    ) : ViewModel() {
        private val mutable = MutableStateFlow(WatchersState())
        val state = mutable.asStateFlow()
        private var read: Job? = null
        private var history: Job? = null
        private var pendingNotification: String? = null
        private var revealCreation = false

        init {
            refresh()
        }

        fun refresh() = loadWatchers()

        internal suspend fun check(
            watcherId: String,
            checkId: String,
        ) = repository.check(watcherId, checkId)

        fun openFromNotification(id: String) {
            select(null)
            draft(null)
            pendingNotification = id
            loadWatchers()
        }

        private fun loadWatchers() {
            read?.cancel()
            read =
                viewModelScope.launch {
                    try {
                        val items = repository.list()
                        mutable.update { current ->
                            current.copy(
                                items = items,
                                creations = if (revealCreation) current.creations + 1 else current.creations,
                                selected = items.find { it.id == current.selected?.id },
                                loading = false,
                                error = null,
                            )
                        }
                        revealCreation = false
                        val notificationTarget = pendingNotification
                        if (notificationTarget != null) {
                            val target = items.find { it.id == notificationTarget }
                            select(target)
                            if (target == null) {
                                mutable.update { it.copy(editor = null, error = "This watcher is no longer available.") }
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        mutable.update { it.copy(loading = false, error = "Couldn’t load watchers. Try refreshing.") }
                    }
                }
        }

        fun refreshWhileVisible() {
            if (state.value.busy || state.value.editor != null || read?.isActive == true) return
            refresh()
            state.value.selected?.let { if (history?.isActive != true) loadHistory(it) }
        }

        fun select(item: Watcher?) {
            pendingNotification = null
            history?.cancel()
            mutable.update { it.copy(selected = item, checks = emptyList(), checking = item != null, historyError = null, error = null) }
            if (item != null) loadHistory(item)
        }

        private fun loadHistory(item: Watcher) {
            history =
                viewModelScope.launch {
                    try {
                        val checks = repository.history(item.id)
                        mutable.update { it.copy(checks = checks, checking = false, historyError = null) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        mutable.update { it.copy(checking = false, historyError = "Couldn’t load check history.") }
                    }
                }
        }

        suspend fun loadSources(event: Boolean) {
            mutable.update { it.copy(catalogError = null) }
            try {
                if (event) {
                    val list = devices.devices().filter { it.status != "revoked" }
                    mutable.update { it.copy(devices = list) }
                } else {
                    val list = catalog.functions().filter { it.provider == "gaia-framework" }.sortedBy { it.name }
                    mutable.update { it.copy(functions = list) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutable.update { it.copy(catalogError = "Couldn’t load observation sources. Reopen the editor to retry.") }
            }
        }

        fun edit(
            source: Watcher?,
            watchingAgain: Boolean = false,
        ) {
            pendingNotification = null
            val draft = source?.let(WatcherDraft::from) ?: WatcherDraft()
            mutable.update {
                it.copy(
                    original = if (watchingAgain) null else source,
                    editor = if (watchingAgain) draft.copy(settings = draft.settings.copy(baseline = true)) else draft,
                    watchingAgain = watchingAgain,
                    error = null,
                )
            }
        }

        fun draft(value: WatcherDraft?) = mutable.update { it.copy(editor = value, error = null) }

        fun save() {
            val original = state.value.original
            val draft = state.value.editor ?: return
            mutate {
                val changes = draft.body(original)
                if (!draft.event && "observe" in changes) {
                    val fn = state.value.functions.firstOrNull { it.name == draft.source }
                    val required = (fn?.parameters?.get("required") as? JsonArray).orEmpty()
                    val arguments =
                        changes
                            .getValue("observe")
                            .jsonObject
                            .getValue("arguments")
                            .jsonObject
                    val missing = required.firstOrNull { it.jsonPrimitive.content !in arguments }
                    require(missing == null) { "Enter a value for ${missing?.jsonPrimitive?.content}." }
                }
                if (original == null || changes.isNotEmpty()) repository.save(original?.id, changes)
                if (original == null) revealCreation = true
                mutable.update { it.copy(editor = null) }
            }
        }

        fun pause(item: Watcher) = mutate { repository.pause(item.id) }

        fun resume(item: Watcher) = mutate { repository.resume(item.id) }

        fun delete(item: Watcher) =
            mutate {
                repository.delete(item.id)
                select(null)
            }

        private fun mutate(action: suspend () -> Unit) {
            if (state.value.busy) return
            mutable.update { it.copy(busy = true, error = null) }
            viewModelScope.launch {
                try {
                    action()
                    refresh()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (invalid: IllegalArgumentException) {
                    mutable.update { it.copy(error = invalid.message) }
                } catch (_: Exception) {
                    mutable.update { it.copy(error = "Couldn’t confirm the change. Refresh and try again.") }
                } finally {
                    mutable.update { it.copy(busy = false) }
                }
            }
        }
    }
