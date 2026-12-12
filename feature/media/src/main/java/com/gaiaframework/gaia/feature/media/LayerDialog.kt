package com.gaiaframework.gaia.feature.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.model.SavedImageReference
import com.gaiaframework.gaia.core.ui.LayerCanvas
import com.gaiaframework.gaia.core.ui.LayerInput
import com.gaiaframework.gaia.core.ui.OpenLayerDraftButton
import com.gaiaframework.gaia.core.ui.SavedImageCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun LayerDialog(
    state: CreationState,
    vm: MediaCreationViewModel,
) {
    val item = state.editor ?: return
    var showOriginal by remember(item.id) { mutableStateOf(false) }
    var dirty by remember(item.id) { mutableStateOf(false) }
    var confirmClose by remember(item.id) { mutableStateOf(false) }
    val close = { if (dirty) confirmClose = true else vm.closeEditor() }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(12.dp)) {
            TextButton(onClick = close) { Text("Close layer editor") }
            val document = state.document
            if (!com.gaiaframework.gaia.core.ui
                    .supportsLayerEditor()
            ) {
                Text("Update Android System WebView to use the layer editor.")
            } else if (document != null) {
                LayerCanvas(
                    LayerInput(item.id, item.name, document, state.edits),
                    { showOriginal = true },
                    {
                        dirty =
                            it
                    },
                    vm::rememberDraft,
                )
            } else {
                Text("Edit layers", style = MaterialTheme.typography.titleLarge)
                Text("Prepare an editable document using this image’s original provider.")
                Button(onClick = vm::prepareLayers, enabled = !state.preparing) { Text("Prepare layers") }
                OpenLayerDraftButton(item.id, vm::restoreDraft)
                if (state.preparing) CircularProgressIndicator()
                if (state.message.isNotEmpty()) Text(state.message)
            }
        }
    }
    if (showOriginal) {
        AlertDialog(
            onDismissRequest = { showOriginal = false },
            title = { Text("Original image") },
            text = { SavedImageCard(item.imageReference(), showActions = false) },
            confirmButton = { TextButton(onClick = { showOriginal = false }) { Text("Close") } },
        )
    }
    if (confirmClose) {
        AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text("Discard unsaved layer edits?") },
            confirmButton = { TextButton(onClick = vm::closeEditor) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { confirmClose = false }) { Text("Keep editing") } },
        )
    }
}

@Composable
fun ChatLayerAction(
    reference: SavedImageReference,
    vm: MediaCreationViewModel,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    if (state.catalogs["image"].orEmpty().none { it.id == reference.generationModel && it.capabilities.supportsLayerEditor }) return
    var error by remember(reference.mediaId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    TextButton(onClick = {
        scope.launch {
            try {
                val item = vm.source(reference.mediaId)
                if (item.generationModel == reference.generationModel) vm.openEditor(item) else error = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = true
            }
        }
    }) { Text("Edit layers") }
    if (error) Text("Could not open this library image.")
    if (state.editor?.id == reference.mediaId) LayerDialog(state, vm)
}
