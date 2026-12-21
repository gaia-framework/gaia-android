package com.gaiaframework.gaia.feature.chats.answers

import com.gaiaframework.gaia.core.domain.chat.AnswerRepository
import com.gaiaframework.gaia.core.model.AnswerSelections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal enum class SaveStatus { Local, Loading, Ready, Saving, Saved, Conflict, Error }

internal data class ChoiceState(
    val inputs: Map<String, String> = emptyMap(),
    val status: SaveStatus = SaveStatus.Local,
)

// Main-thread confined. One writer per invocation. Delegating the debounce to the screen scope preserves
// changes when a LazyColumn item scrolls away. No inputs enter saved instance state or local storage.
internal class AnswerStore(
    private val scope: CoroutineScope,
    private val repository: AnswerRepository?,
) {
    private val mutable = MutableStateFlow(ChoiceState())
    val state = mutable.asStateFlow()
    private var part: Part? = null
    private var previous = emptyList<Part>()
    private var remote: AnswerSelections? = null
    private var writer: Job? = null
    private var pending: Job? = null

    fun connect(
        current: Part,
        before: List<Part>,
    ) {
        if (current == part) return
        val streaming = part?.key == null && part?.document == current.document
        writer?.cancel()
        pending?.cancel()
        remote = null
        writer = null
        if (!streaming) mutable.value = ChoiceState()
        part = current
        previous = before
        if (current.key != null && repository != null && current.document.nodes.any { it.persists }) load()
    }

    fun change(
        id: String,
        value: String,
    ) {
        val node = part?.document?.nodes?.find { it.id == id } ?: return
        mutable.value = state.value.copy(inputs = state.value.inputs + (id to value.take(180)))
        if (node.persists) schedule()
    }

    fun reset() {
        clearChoices()
        schedule()
    }

    private fun clearChoices() {
        val keys =
            part
                ?.document
                ?.nodes
                .orEmpty()
                .filter { it.persists }
                .map { it.id }
                .toSet()
        mutable.value = state.value.copy(inputs = state.value.inputs - keys)
    }

    fun retry() {
        if (state.value.status == SaveStatus.Conflict) {
            clearChoices()
            load()
        } else if (remote == null) {
            load()
        } else {
            flush()
        }
    }

    private fun status(next: SaveStatus) {
        mutable.value = state.value.copy(status = next)
    }

    private suspend fun inherited(nodes: List<Block>): Map<String, String> {
        val saved = previous.filter { it.key != null && it.document.nodes.any(Block::persists) }
        val values =
            saved.flatMap {
                val result = requireNotNull(repository).load(requireNotNull(it.key))
                it.document.nodes
                    .restore(result.values)
                    .toList()
            }
        return nodes.inherit(saved.flatMap { it.document.nodes }, values.toMap())
    }

    private fun load() {
        val current = part ?: return
        val key = current.key ?: return
        val api = repository ?: return
        remote = null
        status(SaveStatus.Loading)
        writer =
            scope.launch {
                try {
                    val snapshot = api.load(key)
                    val nodes = current.document.nodes
                    val restored = if (snapshot.revision == 0L) inherited(nodes) else nodes.restore(snapshot.values)
                    if (current != part) return@launch
                    applySnapshot(snapshot, restored, nodes)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (current == part) status(SaveStatus.Error)
                }
            }
    }

    private fun applySnapshot(
        snapshot: AnswerSelections,
        restored: Map<String, String>,
        nodes: List<Block>,
    ) {
        remote = snapshot
        val local = state.value.inputs
        val status = if (snapshot.revision > 0) SaveStatus.Saved else SaveStatus.Ready
        mutable.value = ChoiceState(restored + local, status)
        // Opening a saved answer is read-only. Save only a carried revision or an edit made while loading.
        val carried = snapshot.revision == 0L && restored.isNotEmpty()
        if (carried || nodes.encode(local).isNotEmpty()) schedule()
    }

    private fun schedule() {
        if (remote == null || state.value.status in setOf(SaveStatus.Conflict, SaveStatus.Error)) return
        pending?.cancel()
        status(SaveStatus.Saving)
        pending =
            scope.launch {
                delay(220)
                if (writer?.isActive != true && state.value.status == SaveStatus.Saving) flush()
            }
    }

    private suspend fun savePending(
        current: Part,
        api: AnswerRepository,
    ): Boolean {
        val old = requireNotNull(remote)
        val values = current.document.nodes.encode(state.value.inputs)
        if (values == old.values) {
            status(if (old.revision > 0) SaveStatus.Saved else SaveStatus.Ready)
            return false
        }
        val saved = api.save(requireNotNull(current.key), AnswerSelections(old.revision, values))
        if (current != part) return false
        if (saved == null) {
            status(SaveStatus.Conflict)
            return false
        }
        check(saved.revision > old.revision && saved.values == values)
        remote = saved
        return true
    }

    private fun flush() {
        val current = part ?: return
        if (current.key == null) return
        val api = repository ?: return
        status(SaveStatus.Saving)
        writer =
            scope.launch {
                try {
                    while (current == part && savePending(current, api)) {
                        // If another edit arrived during the request, serialize it after this revision.
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (current == part) status(SaveStatus.Error)
                }
            }
    }
}
