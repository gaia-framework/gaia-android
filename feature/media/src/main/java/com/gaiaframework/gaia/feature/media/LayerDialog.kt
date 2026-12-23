package com.gaiaframework.gaia.feature.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaDialogContent
import com.gaiaframework.gaia.core.ui.LayerCanvas
import com.gaiaframework.gaia.core.ui.LayerInput
import com.gaiaframework.gaia.core.ui.OpenLayerDraftButton
import com.gaiaframework.gaia.core.ui.SavedImageCard
import com.gaiaframework.gaia.core.ui.supportsLayerEditor
import kotlinx.coroutines.launch

@Composable
internal fun LayerDialog(
    state: CreationState,
    vm: MediaCreationViewModel,
) {
    val editor = state.editor ?: return
    val item = editor.source
    val draft = editor.draft
    if (draft == null || !supportsLayerEditor()) {
        PrepareLayersDialog(editor, vm)
        return
    }
    var showOriginal by remember(item.id) { mutableStateOf(false) }
    var dirty by rememberSaveable(item.id) { mutableStateOf(false) }
    var confirmClose by remember(item.id) { mutableStateOf(false) }
    val close = { if (dirty) confirmClose = true else vm.closeEditor() }
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()) {
            LayerCanvas(
                LayerInput(item.id, item.name, draft.svg, draft.edits),
                { showOriginal = true },
                { dirty = it },
                vm::rememberDraft,
                close,
            )
        }
    }
    if (showOriginal) {
        AlertDialog(
            onDismissRequest = { showOriginal = false },
            title = { Text(stringResource(R.string.media_layers_original_title)) },
            text = { SavedImageCard(item.imageReference(), showActions = false) },
            confirmButton = { TextButton(onClick = { showOriginal = false }) { Text(stringResource(R.string.gaia_media_close)) } },
        )
    }
    if (confirmClose) {
        AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text(stringResource(R.string.media_layers_discard_title)) },
            text = { Text(stringResource(R.string.media_layers_discard_help)) },
            confirmButton = {
                TextButton(onClick = vm::closeEditor) {
                    Text(stringResource(R.string.media_layers_discard), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClose = false }) { Text(stringResource(R.string.media_layers_keep)) }
            },
        )
    }
}

@Composable
private fun PrepareLayersDialog(
    editor: LayerEditorState,
    vm: MediaCreationViewModel,
) {
    val ready = supportsLayerEditor()
    val receipt = editor.documentId != null
    val resume = editor.canResume
    AlertDialog(
        onDismissRequest = { if (!editor.preparing) vm.closeEditor() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        modifier = Modifier.safeDrawingPadding().widthIn(max = 560.dp).fillMaxWidth(0.94f),
        title = { Text(stringResource(R.string.media_edit_layers)) },
        text = { LayerSetup(editor, vm, ready) },
        confirmButton = {
            if (ready && !editor.preparing) {
                val label =
                    when {
                        receipt -> R.string.gaia_media_try_again
                        resume -> R.string.media_layers_resume
                        else -> R.string.media_layers_prepare
                    }
                Button(onClick = vm::prepareLayers, enabled = editor.request() != null) { Text(stringResource(label)) }
            }
        },
        dismissButton = {
            TextButton(onClick = vm::closeEditor) {
                Text(stringResource(if (editor.preparing) R.string.media_layers_stop else R.string.gaia_media_close))
            }
        },
    )
}

@Composable
private fun LayerSetup(
    editor: LayerEditorState,
    vm: MediaCreationViewModel,
    ready: Boolean,
) {
    val receipt = editor.documentId != null
    GaiaDialogContent {
        editor.failure?.let { LayerError(it) }
        when {
            !ready -> Text("Update Android System WebView to use the layer editor.")
            editor.preparing -> {
                Text(stringResource(if (receipt) R.string.media_layers_opening else R.string.media_layers_preparing))
                LinearProgressIndicator(Modifier.fillMaxWidth())
                if (!receipt) Text(stringResource(R.string.media_layers_wait_hint), style = MaterialTheme.typography.bodySmall)
            }
            !receipt -> {
                LayerChoices(editor, vm::configureEditor)
                if (!editor.canResume) LayerNotice()
                OpenLayerDraftButton(editor.source.id) { svg, edits -> vm.rememberDraft(svg, edits, imported = true) }
            }
        }
    }
}

@Composable
private fun LayerNotice() {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Info, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            stringResource(R.string.media_layers_warning),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LayerError(failure: LayerFailure) {
    val message =
        when (failure) {
            LayerFailure.BUSY -> R.string.media_layers_busy
            LayerFailure.UNAVAILABLE -> R.string.media_layers_receipt_error
            LayerFailure.EXTRACTION -> R.string.media_layers_prepare_error
        }
    Text(
        stringResource(message),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun LayerChoices(
    editor: LayerEditorState,
    change: (LayerEditorState) -> Unit,
) {
    val model = editor.model ?: return
    val choices = editor.models.map { GaiaChoice(it.id, it.displayName.ifBlank { it.id }, it.provider) }
    if (choices.size > 1) {
        GaiaChoicePicker(stringResource(R.string.media_layers_model), model.id, choices) { selected ->
            change(editor.copy(model = editor.models.first { it.id == selected }))
        }
    } else {
        Text(choices.single().title, style = MaterialTheme.typography.titleMedium)
    }
    when {
        editor.guided -> LayerGuidance(editor, change)
        model.capabilities.layerization == "text" -> Text(stringResource(R.string.media_layers_text))
        else -> Text(stringResource(R.string.media_layers_original))
    }
}

@Composable
private fun LayerGuidance(
    editor: LayerEditorState,
    change: (LayerEditorState) -> Unit,
) {
    OutlinedTextField(
        value = editor.prompt,
        onValueChange = { change(editor.copy(prompt = it)) },
        label = { Text(stringResource(R.string.media_layers_focus)) },
        placeholder = { Text(stringResource(R.string.media_layers_hint)) },
        supportingText = {
            if (editor.prompt.isBlank()) {
                Text(stringResource(R.string.media_layers_auto))
            } else {
                Text(stringResource(R.string.media_layers_prompt_limit, editor.prompt.length, LAYER_PROMPT_LIMIT))
            }
        },
        isError = editor.prompt.length > LAYER_PROMPT_LIMIT,
        modifier = Modifier.fillMaxWidth(),
        minLines = 2,
        maxLines = 4,
    )
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(editor.editableText, role = Role.Switch) { change(editor.copy(editableText = it)) },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.media_layers_editable), style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(if (editor.editableText) R.string.media_layers_editable_on else R.string.media_layers_editable_off),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = editor.editableText, onCheckedChange = null)
    }
}

@Composable
internal fun LibraryLayerAction(
    item: MediaItem,
    creation: MediaCreationViewModel?,
) {
    if (creation == null || !item.readyImage) return
    val studio by creation.state.collectAsStateWithLifecycle()
    if (studio.layerModels(item.generationModel, item.mimeType).isNotEmpty()) {
        LayerAction { creation.openEditor(item) }
    }
}

@Composable
private fun LayerAction(
    prepared: Boolean = false,
    loading: Boolean = false,
    open: () -> Unit,
) {
    val label = stringResource(if (prepared) R.string.media_open_layers else R.string.media_edit_layers)
    val content: @Composable () -> Unit = {
        if (loading) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Icon(Icons.Outlined.Layers, null, Modifier.size(20.dp))
        }
        Text(label, Modifier.padding(start = 8.dp))
    }
    if (prepared) {
        FilledTonalButton(open, enabled = !loading) { content() }
    } else {
        OutlinedButton(open, enabled = !loading) { content() }
    }
}

@Composable
fun ChatLayerAction(
    reference: SavedImageReference,
    vm: MediaCreationViewModel,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val documentId = reference.layerDocumentId
    if (documentId == null && state.layerModels(reference.generationModel, reference.mimeType).isEmpty()) return
    var error by remember(reference.mediaId, documentId) { mutableStateOf(false) }
    var loading by remember(reference.mediaId, documentId) { mutableStateOf(false) }
    var presenting by rememberSaveable(reference.mediaId, documentId) { mutableStateOf(false) }
    LaunchedEffect(state.editor == null) { if (state.editor == null) presenting = false }
    val scope = rememberCoroutineScope()
    LayerAction(documentId != null, loading) {
        loading = true
        error = false
        scope.launch {
            try {
                presenting = vm.openChatLayer(reference)
                error = !presenting
            } finally {
                loading = false
            }
        }
    }
    if (error) Text(stringResource(R.string.media_layers_source_error), color = MaterialTheme.colorScheme.error)
    if (presenting && state.editor?.matches(reference) == true) LayerDialog(state, vm)
}
