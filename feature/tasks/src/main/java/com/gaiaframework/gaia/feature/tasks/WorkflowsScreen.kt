package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.core.model.WorkflowStep
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Composable
fun WorkflowsScreen(
    model: WorkflowsViewModel,
    initialExecution: String?,
    openRoute: (String) -> Unit,
    openTemplate: () -> Unit,
    saveTemplate: (String) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(model, initialExecution) { model.load(initialExecution) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            model.refreshActivity()
            while (true) {
                delay(5000)
                model.poll()
            }
        }
    }
    androidx.activity.compose.BackHandler(
        enabled = !state.libraryVisible && initialExecution == null,
        onBack = model::browse,
    )
    val scroll = androidx.compose.runtime.key(state.libraryVisible, state.selected?.id) { rememberScrollState() }
    Column(Modifier.verticalScroll(scroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Workflows", style = MaterialTheme.typography.headlineMedium)
        WorkflowFeedback(state)
        if (state.capabilities == null) {
            if (!state.busy) TextButton(onClick = { model.load(initialExecution) }) { Text("Reconnect to workflows") }
            return@Column
        }
        ConnectionRecovery(state, model)
        if (state.libraryVisible) {
            WorkflowLibrary(state, model)
            WorkflowTemplatesPanel(state.copy(selected = null), model, openTemplate, saveTemplate)
            return@Column
        }
        TextButton(onClick = model::browse, enabled = !state.busy) { Text("Saved workflows") }
        if (state.canEdit) WorkflowDraftActions(state, model)
        WorkflowVersionPanel(state, model)
        androidx.compose.runtime.key(state.selected?.id) { WorkflowDesignPanel(state, model) }
        WorkflowExecutionPanel(state, model, openRoute)
        WorkflowBindingsPanel(state, model)
        WorkflowTemplatesPanel(state, model, openTemplate, saveTemplate)
    }
}

@Composable
private fun WorkflowDesignPanel(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    WorkflowStudio(state, model)
    val record = state.selected
    when {
        state.canEdit -> {
            WorkflowAuthor(state, model)
            if (record != null) WorkflowArchiveAction(record, state.busy, model::archive)
        }
        record?.archived == true -> WorkflowArchivedDetails(record)
        else -> Text("This workflow needs a newer server or app to edit.")
    }
}

@Composable
private fun WorkflowAuthor(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    var advanced by remember { mutableStateOf(false) }
    val targets =
        remember(
            state.draft,
        ) { runCatching { WorkflowGraphEditor.targets(WorkflowGraphEditor.parse(state.draft)) }.getOrDefault(emptyList()) }
    var target by remember(targets) { mutableStateOf(targets.firstOrNull()) }
    var kind by remember { mutableStateOf<String?>(null) }
    WorkflowContractsPanel(state, model)
    Text("Steps", style = MaterialTheme.typography.titleMedium)
    if (targets.isNotEmpty()) {
        Text("Insert before")
        Choices(targets.map { it to it }, target) { target = it }
        Text("Step type")
        Choices(
            state.capabilities
                ?.nodeKinds
                .orEmpty()
                .filter { it in WorkflowGraphEditor.supportedKinds }
                .map { it to it },
            null,
        ) { kind = it }
    }
    kind?.let { selected ->
        val before = target
        if (before != null) {
            ConfigureStep(StepInsertion(selected, before, targets), model, { kind = null }) { node ->
                model.insert(node, before)
                kind = null
            }
        }
    }
    TextButton(onClick = { advanced = !advanced }) { Text(if (advanced) "Hide graph editor" else "Edit graph and connections") }
    if (advanced) {
        WorkflowConnections(state.draft, targets, model::connect)
        Field("Workflow graph JSON", state.draft, model::editGraph)
    }
}

@Composable
private fun WorkflowConnections(
    draft: String,
    targets: List<String>,
    connect: (String, String) -> Unit,
) {
    val edges =
        remember(draft) {
            runCatching {
                WorkflowGraphEditor.parse(draft).getValue("edges").jsonArray.map { item ->
                    val edge = item.jsonObject
                    edge.getValue("id").jsonPrimitive.content to
                        listOf("from", "outcome", "to")
                            .joinToString(" · ") { edge.getValue(it).jsonPrimitive.content }
                }
            }.getOrDefault(emptyList())
        }
    var selected by remember(edges) { mutableStateOf<String?>(null) }
    if (edges.isEmpty()) return
    Text("Connections")
    Choices(edges, selected) { selected = it }
    selected?.let { edge ->
        Text("Destination step")
        Choices(targets.map { it to it }, null) { connect(edge, it) }
    }
}

@Composable
private fun WorkflowExecutionPanel(
    state: WorkflowsState,
    model: WorkflowsViewModel,
    openRoute: (String) -> Unit,
) {
    var confirmCancel by remember { mutableStateOf(false) }
    Text("Executions", style = MaterialTheme.typography.titleLarge)
    if (state.canEdit) WorkflowStartControls(state, model)
    Choices(state.executions.map { it.id to it.status + " · " + it.id.take(8) }, state.run?.id, model::inspect)
    state.run?.let { run ->
        Text(run.status + " · " + run.runtimeProfile)
        ExecutionSummary(run, state, model)
        WorkflowWatcherEvidence(run.binding?.watcherLink(state.bindings), openRoute)
        Row {
            TextButton(onClick = { model.inspect(run.id) }, enabled = !state.busy) { Text("Refresh") }
            if (run.status !in setOf("completed", "failed", "cancelled")) {
                TextButton(onClick = { confirmCancel = true }, enabled = !state.busy) { Text("Cancel execution") }
            }
        }
        state.steps.forEach { StepResult(it, state, model, openRoute) }
        state.events.forEach { Text(it.sequence.toString() + " · " + it.type) }
    }
    if (confirmCancel) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            title = { Text("Cancel this execution?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmCancel = false
                    model.cancel()
                }) { Text("Cancel execution") }
            },
            dismissButton = { TextButton(onClick = { confirmCancel = false }) { Text("Keep running") } },
        )
    }
}

@Composable
private fun WorkflowStartControls(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    Choices(
        state.capabilities
            ?.profiles
            .orEmpty()
            .map { it to it },
        state.profile,
        model::profile,
    )
    WorkflowSelectedPin(state, "This run will use version")
    Field("Run input JSON", state.input, model::editInput)
    Button(onClick = model::start, enabled = !state.busy && state.canUseVersion && state.requestedExecution == null) {
        Text("Run published version")
    }
}

@Composable
private fun StepResult(
    step: WorkflowStep,
    state: WorkflowsState,
    model: WorkflowsViewModel,
    openRoute: (String) -> Unit,
) {
    Text(step.nodeId + " · " + step.status)
    step.mappedInput?.let { Text("Mapped input · " + it.toString()) }
    step.supersedesOccurrenceId?.let { Text("Repeats occurrence " + it) }
    step.supersededByOccurrenceId?.let { Text("Repeated by occurrence " + it) }
    step.output?.let { SelectionContainer { Text(it.toString()) } }
    if (step.kind == "agent" && (step.reference != null || (step.output as? JsonObject)?.get("runId") != null)) {
        TextButton(onClick = { model.openChild(step, openRoute) }, enabled = !state.busy) { Text("Open agent conversation") }
    }
    StepReview(step, state, model)
    StepRecovery(step, state, model)
}

@Composable
private fun StepReview(
    step: WorkflowStep,
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    var reviewing by remember(step.id) { mutableStateOf(false) }
    if (step.status == "waiting" && step.kind in setOf("decision", "tool", "device")) {
        TextButton(onClick = {
            if (step.kind ==
                "decision"
            ) {
                reviewing = true
            } else {
                model.review(step)
            }
        }, enabled = !state.busy) { Text("Review step") }
    }
    val preview = state.approval?.takeIf { it.id == step.operationId }
    if (reviewing || preview != null) {
        val close = {
            reviewing = false
            model.closePreview()
        }
        val decide = { choice: String ->
            reviewing = false
            model.decide(step, choice)
        }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(preview?.name ?: step.nodeId) },
            text = { Text(preview?.argumentsPreview?.toString() ?: state.prompts[step.nodeId].orEmpty()) },
            confirmButton = { TextButton(onClick = { decide("approve") }) { Text("Approve") } },
            dismissButton = {
                Row {
                    TextButton(onClick = close) { Text("Close") }
                    TextButton(onClick = { decide("reject") }) { Text("Reject") }
                }
            },
        )
    }
}

@Composable
private fun StepRecovery(
    step: WorkflowStep,
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    var evidence by remember(step.id) { mutableStateOf("") }
    if (state.run?.status == "needs_attention" && step.status == "needs_attention") {
        Field("Verified outcome evidence", evidence, { evidence = it })
        if (evidence.isNotBlank()) {
            ConfirmWorkflowAction(
                "Repeat operation",
                "This can duplicate an external action. A separate operation will require fresh approval.",
                state.busy,
            ) {
                model.resolve(step, "repeat", evidence)
            }
        }
        Choices(listOf("completed" to "Mark completed", "failed" to "Mark failed"), null) { model.resolve(step, it, evidence) }
    }
}

@Composable
private fun WorkflowBindingsPanel(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    if (state.selected?.publishedVersion == null) return
    var open by remember { mutableStateOf(false) }
    var source by remember { mutableStateOf("""{"kind":"watcher","id":"","mode":"per-match"}""") }
    var mapping by remember { mutableStateOf("{}") }
    TextButton(onClick = { open = !open }) { Text("Trigger bindings") }
    if (!open) return
    if (!state.canEdit) {
        state.bindings.forEach { Text(it.source.toString() + " · v" + it.version + " · " + it.status) }
        return
    }
    val kinds =
        listOf(
            "watcher" to "Watcher",
            "schedule" to "Schedule",
            "device_event" to "Device event",
            "webhook" to "Webhook",
            "github_webhook" to "GitHub pull request",
        )
    WorkflowSelectedPin(state, "New triggers will use version")
    Choices(kinds, null) {
        source = triggerSource(it)
    }
    TriggerSourceFields(source, model) { source = it }
    TriggerMappings(mapping) { mapping = it }
    Field("Trigger source JSON", source, { source = it })
    Field("Map input names to source paths", mapping, { mapping = it })
    TextButton(onClick = { model.bind(source, mapping) }, enabled = !state.busy && state.canUseVersion) { Text("Add trigger") }
    state.bindings.forEach { item ->
        Text(item.source.toString() + " · v" + item.version + " · " + item.status)
        RetireBinding(item, state.busy) { model.retireBinding(item) }
        if (item.status == "retired") return@forEach
        TextButton(onClick = { model.toggle(item) }, enabled = !state.busy) {
            Text(
                if (item.status ==
                    "active"
                ) {
                    "Pause trigger"
                } else {
                    "Resume trigger"
                },
            )
        }
    }
}

@Composable
private fun WorkflowTemplatesPanel(
    state: WorkflowsState,
    model: WorkflowsViewModel,
    openTemplate: () -> Unit,
    saveTemplate: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    var template by remember(state.template) { mutableStateOf(state.template) }
    var values by remember(template) { mutableStateOf(emptyMap<String, String>()) }
    TextButton(onClick = { open = !open }) { Text("Workflow templates") }
    if (!open) return
    TextButton(onClick = model::exportTemplate, enabled = !state.busy && state.hasPublishedPin) {
        Text("Export published template")
    }
    if (state.selected != null) TextButton(onClick = model::exportDraft, enabled = !state.busy) { Text("Export saved draft") }
    Field("Template JSON", template, { template = it })
    Row {
        TextButton(onClick = openTemplate, enabled = !state.busy) { Text("Open JSON file") }
        TextButton(onClick = { saveTemplate(template) }, enabled = !state.busy && template.isNotBlank()) { Text("Save JSON file") }
    }
    val slots =
        remember(template) {
            runCatching {
                WorkflowGraphEditor
                    .parse(template)
                    .getValue("slots")
                    .jsonArray
                    .map { it.jsonObject }
            }.getOrDefault(emptyList())
        }
    slots.forEach { slot ->
        val id = slot.getValue("id").jsonPrimitive.content
        Field(slot.getValue("label").jsonPrimitive.content, values[id].orEmpty()) { values = values + (id to it) }
    }
    val bindings = templateBindings(slots, values)
    TextButton(onClick = {
        if (bindings != null) model.importTemplate(template, bindings.toString())
    }, enabled = !state.busy && template.isNotBlank() && bindings != null) { Text("Import as a new draft") }
}

@Composable
internal fun Field(
    label: String,
    value: String,
    change: (String) -> Unit,
) = OutlinedTextField(value = value, onValueChange = change, label = { Text(label) }, modifier = Modifier.fillMaxWidth(), maxLines = 12)

@Composable
internal fun Choices(
    items: List<Pair<String, String>>,
    selected: String?,
    choose: (String) -> Unit,
) {
    val chips: @Composable () -> Unit = {
        items.forEach { (id, label) ->
            FilterChip(selected = selected == id, onClick = { choose(id) }, label = { Text(label) })
        }
    }
    if (items.size <= 12) {
        androidx.compose.foundation.layout
            .FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { chips() }
    } else {
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items.size) { index ->
                val (id, label) = items[index]
                FilterChip(selected = selected == id, onClick = { choose(id) }, label = { Text(label) })
            }
        }
    }
}

private fun triggerSource(kind: String): String =
    when (kind) {
        "schedule" -> """{"kind":"schedule","recurrenceRule":"0 0 9 * * *","timezone":"UTC"}"""
        "device_event" -> """{"kind":"device_event","id":"","event":""}"""
        "webhook" -> """{"kind":"webhook","id":""}"""
        "github_webhook" ->
            """{"kind":"github_webhook","installationId":"","repositoryId":"",
                    "repository":"","event":"pull_request"}"""
        else -> """{"kind":"watcher","id":"","mode":"per-match"}"""
    }

@Composable
private fun ExecutionSummary(
    run: com.gaiaframework.gaia.core.model.WorkflowExecution,
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    run.rerunOfExecutionId?.let { Text("Rerun of " + it) }
    if (state.canEdit &&
        run.status in setOf("completed", "failed", "cancelled")
    ) {
        ConfirmWorkflowAction(
            "Run again",
            "Start a separate execution with the original version and input?",
            state.busy || state.requestedExecution != null,
            model::rerun,
        )
    }
    run.reason?.let { Text(it) }
    run.output?.let { SelectionContainer { Text(it.toString()) } }
}

private fun templateBindings(
    slots: List<JsonObject>,
    values: Map<String, String>,
) = runCatching {
    JsonObject(
        slots.associate { slot ->
            val id = slot.getValue("id").jsonPrimitive.content
            val value = values.getValue(id)
            id to
                if (slot.getValue("type").jsonPrimitive.content ==
                    "string"
                ) {
                    JsonPrimitive(value)
                } else {
                    Json.parseToJsonElement(value)
                }
        },
    )
}.getOrNull()

@Composable
private fun ConnectionRecovery(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    val scope = rememberCoroutineScope()
    if (state.retryReads || state.requestedExecution != null) {
        if (state.retryReads && state.run != null && state.requestedExecution == state.run.id) {
            Text("Execution accepted. Refresh to load its details.")
        }
        TextButton(onClick = {
            if (state.requestedExecution != null || state.selected == null || state.libraryVisible) {
                model.load(state.requestedExecution)
            } else {
                scope.launch { model.refreshActivity() }
            }
        }, enabled = !state.busy) { Text("Refresh connection") }
    }
}
