package com.gaiaframework.gaia.feature.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.features.WorkflowRepository
import com.gaiaframework.gaia.core.model.WorkflowApproval
import com.gaiaframework.gaia.core.model.WorkflowBinding
import com.gaiaframework.gaia.core.model.WorkflowCapabilities
import com.gaiaframework.gaia.core.model.WorkflowEvent
import com.gaiaframework.gaia.core.model.WorkflowExecution
import com.gaiaframework.gaia.core.model.WorkflowRecord
import com.gaiaframework.gaia.core.model.WorkflowSnapshot
import com.gaiaframework.gaia.core.model.WorkflowStep
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID
import javax.inject.Inject

data class WorkflowsState(
    val catalog: WorkflowCatalog = WorkflowCatalog(),
    val selected: WorkflowRecord? = null,
    val libraryVisible: Boolean = true,
    val versionLoad: WorkflowLoad = WorkflowLoad.Ready,
    val versions: List<WorkflowSnapshot> = emptyList(),
    val chosenVersion: Int? = null,
    val resources: String = "{}",
    val diagnostics: List<String> = emptyList(),
    val capabilities: WorkflowCapabilities? = null,
    val profile: String = "",
    val name: String = "",
    val draft: String = WorkflowGraphEditor.show(WorkflowGraphEditor.empty),
    val input: String = "{}",
    val executions: List<WorkflowExecution> = emptyList(),
    val run: WorkflowExecution? = null,
    val steps: List<WorkflowStep> = emptyList(),
    val prompts: Map<String, String> = emptyMap(),
    val events: List<WorkflowEvent> = emptyList(),
    val bindings: List<WorkflowBinding> = emptyList(),
    val approval: WorkflowApproval? = null,
    val template: String = "",
    val busy: Boolean = false,
    val retryReads: Boolean = false,
    val requestedExecution: String? = null,
    val message: String = "",
) {
    val hasLocalEdits: Boolean get() {
        val saved = selected
        return name != saved?.name.orEmpty() ||
            !matchesSavedJson(draft, saved?.draft ?: WorkflowGraphEditor.empty) ||
            !matchesSavedJson(resources, saved?.resourceBindings ?: kotlinx.serialization.json.JsonObject(emptyMap()))
    }

    val canEdit: Boolean get() {
        val supported = capabilities ?: return false
        if (1 !in supported.schemaVersions || selected?.archived == true) return false
        return selected?.draft?.let { supported.recognizes(it) } ?: true
    }
}

@HiltViewModel
class WorkflowsViewModel
    @Inject
    constructor(
        internal val repository: WorkflowRepository,
        internal val runs: RunRepository,
        internal val resourceDirectory: WorkflowResourceDirectory? = null,
        internal val teams: com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository? = null,
    ) : ViewModel() {
        private val mutable = MutableStateFlow(WorkflowsState())
        val state = mutable.asStateFlow()
        private val keys = mutableMapOf<String, String>()
        private var queuedExecution: String? = null
        var pendingTemplateExport: String? = null
        internal val activityRefreshLock = Mutex()
        internal var actionGeneration = 0L
            private set
        internal val current get() = mutable.value

        internal fun update(block: (WorkflowsState) -> WorkflowsState) = mutable.update(block)

        fun load(id: String?) {
            if (id != null && current.busy) {
                queuedExecution = id
                return
            }
            action {
                val target = id ?: current.requestedExecution
                update { it.copy(requestedExecution = target) }
                val capabilities = repository.capabilities()
                update {
                    it.copy(
                        capabilities = capabilities,
                        profile = it.profile.ifBlank { capabilities.defaultProfile },
                    )
                }
                if (target == null) {
                    refreshCatalog(current.catalog.query)
                } else {
                    inspectRun(target)
                    update { it.copy(libraryVisible = false, requestedExecution = null) }
                }
            }
        }

        fun editName(value: String) = update { it.copy(name = value) }

        fun editGraph(value: String) = update { it.copy(draft = value) }

        fun editInput(value: String) = update { it.copy(input = value) }

        fun readTemplateFile(
            onLoaded: () -> Unit = {},
            read: suspend () -> String,
        ) = action {
            val raw = read()
            val template = withContext(Dispatchers.Default) { WorkflowGraphEditor.show(WorkflowGraphEditor.parse(raw)) }
            update { it.copy(template = template) }
            onLoaded()
        }

        fun completeTemplateExport(write: (suspend (String) -> Unit)?) {
            val template = pendingTemplateExport
            pendingTemplateExport = null
            if (write == null) return
            viewModelScope.launch {
                runCatching {
                    write(requireNotNull(template) { "Choose Save JSON file again." })
                }.onFailure { error ->
                    if (error is CancellationException || error is Error) throw error
                    update { it.copy(message = error.localizedMessage ?: "Unable to save the workflow template.") }
                }
            }
        }

        fun profile(value: String) = update { it.copy(profile = value) }

        fun newDraft() =
            update {
                WorkflowsState(catalog = it.catalog, capabilities = it.capabilities, profile = it.profile, libraryVisible = false)
            }

        fun browse() =
            action {
                update { it.copy(libraryVisible = true) }
                refreshCatalog(current.catalog.query)
            }

        fun resumeDraft() = update { it.copy(libraryVisible = false) }

        fun select(id: String) {
            if (id == current.selected?.id && current.hasLocalEdits) {
                resumeDraft()
            } else {
                action { open(repository.get(id)) }
            }
        }

        internal suspend fun open(
            record: WorkflowRecord,
            requestedExecution: String? = null,
        ) {
            val id = record.id
            val capabilities = repository.capabilities(projectId = record.projectId)
            update {
                it.copy(
                    selected = record,
                    libraryVisible = false,
                    versions = emptyList(),
                    versionLoad = WorkflowLoad.Loading,
                    chosenVersion = if (it.selected?.id == id) it.chosenVersion ?: record.publishedVersion else record.publishedVersion,
                    diagnostics = emptyList(),
                    resources = WorkflowGraphEditor.show(record.resourceBindings),
                    capabilities = capabilities,
                    name = record.name,
                    draft = WorkflowGraphEditor.show(record.draft),
                    input = if (it.selected?.id == id) it.input else "{}",
                    requestedExecution = requestedExecution,
                    executions = emptyList(),
                    prompts = emptyMap(),
                    run = null,
                    steps = emptyList(),
                    events = emptyList(),
                    bindings = emptyList(),
                    approval = null,
                    template = "",
                )
            }
            refreshVersions(id)
            val runs = repository.executions(id)
            val bindings = repository.bindings(id)
            update { it.copy(executions = runs, bindings = bindings) }
        }

        internal suspend fun inspectRun(id: String) = inspectRun(repository.execution(id))

        internal suspend fun inspectRun(
            run: WorkflowExecution,
            appendEvents: Boolean = false,
            stillCurrent: () -> Boolean = { true },
        ) {
            val id = run.id
            if (current.selected?.id != run.workflowId) {
                open(repository.get(run.workflowId), current.requestedExecution?.takeIf { it == run.id })
            }
            val steps = repository.steps(id)
            val priorEvents = if (appendEvents && current.run?.id == id) current.events else emptyList()
            val events = repository.loadEvents(id, priorEvents)
            val executions = repository.executions(run.workflowId)
            val prompts =
                if (steps.any { it.kind == "decision" && it.status == "waiting" }) {
                    repository
                        .version(run.workflowId, run.version)
                        .getValue("nodes")
                        .jsonArray
                        .mapNotNull { value ->
                            val node = value.jsonObject
                            if (node["kind"]?.jsonPrimitive?.content != "decision") return@mapNotNull null
                            node.getValue("id").jsonPrimitive.content to node.getValue("prompt").jsonPrimitive.content
                        }.toMap()
                } else {
                    emptyMap()
                }
            if (stillCurrent()) {
                update { it.copy(run = run, steps = steps, events = events, executions = executions, approval = null, prompts = prompts) }
            }
        }

        internal suspend fun <T> command(
            identity: String,
            send: suspend (String) -> T,
        ): T {
            val key = keys.getOrPut(identity) { UUID.randomUUID().toString() }
            val result = send(key)
            keys.remove(identity)
            return result
        }

        internal fun action(work: suspend () -> Unit) {
            if (current.busy) return
            actionGeneration++
            update { it.copy(busy = true, message = "", retryReads = false) }
            viewModelScope.launch {
                try {
                    runCatching { work() }.onFailure { cause ->
                        if (cause is CancellationException || cause is Error) throw cause
                        update { it.copy(message = cause.localizedMessage ?: "Workflow request failed.", retryReads = true) }
                    }
                } finally {
                    update { it.copy(busy = false) }
                    val next = queuedExecution
                    queuedExecution = null
                    if (next != null) load(next)
                }
            }
        }
    }

private suspend fun WorkflowRepository.loadEvents(
    id: String,
    previous: List<WorkflowEvent>,
): List<WorkflowEvent> {
    var cursor = previous.lastOrNull()?.sequence ?: 0
    val added = mutableListOf<WorkflowEvent>()
    do {
        val page = events(id, cursor)
        added.addAll(page.events)
        if (page.nextCursor <= cursor) break
        cursor = page.nextCursor
    } while (cursor < page.highWater)
    return if (added.isEmpty()) previous else previous + added
}
