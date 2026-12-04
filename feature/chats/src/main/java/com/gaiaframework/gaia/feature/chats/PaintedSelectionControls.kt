package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.PaintedImageDraft
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.ImagePaintEditor
import com.gaiaframework.gaia.core.ui.PaintBoundaryHint

@Composable
internal fun PaintedSelectionControls(
    state: ChatsUiState,
    onAction: (ChatsAction) -> Unit,
) {
    val source = state.savedImages.firstOrNull() ?: return
    val editors = state.availablePaintEditors()
    val selection = source.paintedDraft
    if (editors.isEmpty() && selection == null) {
        if (state.imageCatalog.editingEnabled && state.imageCatalog.editingModels.any { it.supportsMask }) {
            Text(stringResource(R.string.paint_route_hint), style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    PaintComposerControls(state, source, editors, onAction)
}

@Composable
private fun PaintComposerControls(
    state: ChatsUiState,
    source: com.gaiaframework.gaia.core.model.SavedImageReference,
    editors: List<CatalogModel>,
    onAction: (ChatsAction) -> Unit,
) {
    val selection = source.paintedDraft
    val focus = LocalFocusManager.current
    var editing by retain(source.mediaId, state.selectedConversationId, state.selectedAssistantId) { mutableStateOf(false) }
    val canPaint = editors.isNotEmpty() && state.acceptsPaintInput()
    val model = selection?.editor ?: editors.preferred(state.imageCatalog.editingDefaultModel)
    PaintSelectionActions(selection != null, canPaint, state.isSending, onEdit = {
        focus.clearFocus()
        editing = true
    }, onClear = { onAction(ChatsAction.PaintImage(source.mediaId, null)) })

    fun save(draft: PaintedImageDraft) = onAction(ChatsAction.PaintImage(source.mediaId, draft))
    if (selection != null) {
        SavedSelection(selection, editors, !canPaint && !state.isSending) { save(it) }
    }
    if (editing && model != null && canPaint) {
        ImagePaintEditor(source, state.imageCatalog.maxEditPixels, onDismiss = { editing = false }, editor = model) { png, strokes ->
            save(PaintedImageDraft(source.mediaId, model, png, strokes))
            editing = false
        }
    }
}

private fun List<CatalogModel>.preferred(default: String?): String? = firstOrNull { it.id == default }?.id ?: firstOrNull()?.id

@Composable
private fun PaintSelectionActions(
    applied: Boolean,
    enabled: Boolean,
    sending: Boolean,
    onEdit: () -> Unit,
    onClear: () -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = onEdit, enabled = enabled) {
            Text(stringResource(if (applied) R.string.paint_edit_selection else R.string.paint_select_area))
        }
        if (applied) {
            TextButton(onClick = onClear, enabled = !sending) { Text(stringResource(R.string.paint_clear_selection)) }
        }
    }
}

@Composable
private fun SavedSelection(
    selection: PaintedImageDraft,
    editors: List<CatalogModel>,
    incompatible: Boolean,
    onSelect: (PaintedImageDraft) -> Unit,
) {
    if (editors.isNotEmpty()) {
        GaiaChoicePicker(stringResource(R.string.paint_editor), selection.editor, editors.map { GaiaChoice(it.id, it.name) }) {
            onSelect(PaintedImageDraft(selection.sourceMediaId, it, selection.png, selection.strokes))
        }
        PaintBoundaryHint(selection.editor)
    }
    if (incompatible) Text(stringResource(R.string.paint_incompatible), color = MaterialTheme.colorScheme.error)
}

private fun ChatsUiState.acceptsPaintInput() = attachments.isEmpty() && !isSending
