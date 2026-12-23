package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

private const val SLOTS_PER_PAGE = 6

internal class TemplateValues {
    var project by mutableStateOf<String?>(null)
        private set

    fun chooseProject(
        preview: WorkflowTemplatePreview,
        id: String?,
    ) {
        if (id == project) return
        project = id
        for ((team, revision) in preview.teamRevisions) {
            bindings.remove(team.id)
            bindings.remove(revision.id)
        }
    }

    val text = mutableStateMapOf<String, String>()
    val bindings = mutableStateMapOf<String, JsonElement>()

    fun update(
        slot: TemplateSlot,
        raw: String,
    ) {
        text[slot.id] = raw
        val value = slot.parse(raw)
        if (value == null) bindings.remove(slot.id) else bindings[slot.id] = value
    }
}

@Composable
internal fun WorkflowTemplatesPanel(
    state: WorkflowsState,
    model: WorkflowsViewModel,
    openTemplate: () -> Unit,
    saveTemplate: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    LibraryDisclosure("Workflow templates", open) { open = !open }
    val source = state.template
    val values = remember(source) { TemplateValues() }
    if (!open) return

    var editing by remember(source) { mutableStateOf(false) }
    Text("Import a template as a separate draft. Review replacement values before you run it.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = openTemplate, enabled = !state.busy && !editing) { Text("Open JSON file") }
        TextButton(onClick = { editing = !editing }, enabled = !state.busy) {
            Text(
                if (editing) {
                    "Cancel editing"
                } else if (source.isBlank()) {
                    "Paste JSON"
                } else {
                    "Edit JSON"
                },
            )
        }
    }

    if (editing) {
        TemplateJsonEditor(source, state.busy) { raw ->
            model.readTemplateFile(onLoaded = { editing = false }) { raw }
        }
        return
    }
    if (!state.libraryVisible && state.selected != null) TemplateExports(state, model)
    if (source.isNotBlank()) {
        key(source) { TemplatePreviewPanel(state, model, saveTemplate, values) }
    }
}

@Composable
private fun TemplateJsonEditor(
    source: String,
    busy: Boolean,
    preview: (String) -> Unit,
) {
    var text by remember(source) { mutableStateOf(source) }
    Field("Template JSON", text) { text = it }
    Button(
        onClick = { preview(text) },
        enabled = !busy && text.isNotBlank() && text != source,
    ) { Text("Preview template") }
}

@Composable
private fun TemplateExports(
    state: WorkflowsState,
    model: WorkflowsViewModel,
) {
    Text("Export from this workflow", style = MaterialTheme.typography.titleSmall)
    Text(
        if (state.hasPublishedPin) {
            "Version " + state.chosenVersion + " or your last saved draft. Unsaved edits are excluded."
        } else {
            "Save changes first to include them in your template."
        },
        style = MaterialTheme.typography.bodySmall,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.hasPublishedPin) {
            TextButton(onClick = model::exportTemplate, enabled = !state.busy) { Text("Export published template") }
        }
        TextButton(onClick = model::exportDraft, enabled = !state.busy) { Text("Export saved draft") }
    }
}

@Composable
private fun TemplatePreviewPanel(
    state: WorkflowsState,
    model: WorkflowsViewModel,
    saveTemplate: (String) -> Unit,
    values: TemplateValues,
) {
    val source = state.template
    val result by produceState<Result<WorkflowTemplatePreview>?>(null, source) {
        value =
            withContext(Dispatchers.Default) {
                previewWorkflowTemplate(source)
            }
    }
    val preview = result?.getOrNull()
    if (preview == null) {
        if (result == null) {
            Text("Reading template…")
        } else {
            Text("Check the JSON or open a GAIA workflow template file.", color = MaterialTheme.colorScheme.error)
        }
        return
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(preview.name, style = MaterialTheme.typography.titleMedium)
            Text(stepCountLabel(preview.steps), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = { saveTemplate(source) }, enabled = !state.busy) { Text("Save JSON file") }
        }
    }

    val catalog = importTeamCatalog(preview, model, values)
    if (preview.fields.isNotEmpty()) TemplateInputPages(preview, values, catalog)

    val ready = !state.busy && preview.readyToImport(values, catalog)
    val importDraft = { model.importTemplate(source, JsonObject(values.bindings.toMap()).toString(), values.project) }
    val hasEdits = remember(state.draft, state.name, state.resources, state.selected) { state.hasLocalEdits }
    if (hasEdits) {
        ConfirmWorkflowAction(
            "Import as a new draft",
            "Importing opens a new draft and discards unsaved changes in the current editor.",
            !ready,
        ) { importDraft() }
    } else {
        Button(onClick = { importDraft() }, enabled = ready) { Text("Import as a new draft") }
    }
}

@Composable
private fun TemplateInputPages(
    preview: WorkflowTemplatePreview,
    values: TemplateValues,
    catalog: AgentTeamCatalog?,
) {
    val slots = preview.fields
    var start by remember { mutableIntStateOf(0) }
    val end = minOf(start + SLOTS_PER_PAGE, slots.size)
    Text(
        "Replacement values · ${slots.count { it.id in values.bindings }} of ${slots.size} ready",
        style = MaterialTheme.typography.titleSmall,
    )
    Text("Values apply to the new draft only. Use your GAIA connections for credentials.", style = MaterialTheme.typography.bodySmall)
    slots.subList(start, end).forEach { slot ->
        key(slot.id) {
            val revision = preview.teamRevisions[slot]
            if (revision == null) TemplateInput(slot, values) else TemplateTeam(slot, revision, values, catalog)
        }
    }
    if (slots.size > SLOTS_PER_PAGE) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { start -= SLOTS_PER_PAGE }, enabled = start > 0) { Text("Previous") }
            Text("Values ${start + 1}–$end", modifier = Modifier.padding(vertical = 12.dp))
            TextButton(onClick = { start += SLOTS_PER_PAGE }, enabled = end < slots.size) { Text("Next") }
        }
    }
}

@Composable
private fun TemplateInput(
    slot: TemplateSlot,
    values: TemplateValues,
) {
    val value = values.text[slot.id].orEmpty()
    val hint =
        when (slot.type) {
            "number" -> "Positive version number"
            "json" -> "JSON value, for example \"ready\" or true"
            else -> "Text"
        }
    OutlinedTextField(
        value = value,
        label = { Text(slot.label) },
        onValueChange = { values.update(slot, it) },
        maxLines = if (slot.type == "json") 6 else 2,
        isError = value.isNotEmpty() && slot.id !in values.bindings,
        supportingText = { Text(hint) },
        keyboardOptions = KeyboardOptions(keyboardType = if (slot.type == "number") KeyboardType.Number else KeyboardType.Text),
        modifier = Modifier.fillMaxWidth(),
    )
}
