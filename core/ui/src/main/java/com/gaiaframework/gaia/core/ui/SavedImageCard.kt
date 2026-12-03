package com.gaiaframework.gaia.core.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.features.ImageMediaRepository
import com.gaiaframework.gaia.core.model.SavedImageReference
import kotlinx.coroutines.launch

val LocalImageMediaRepository = staticCompositionLocalOf<ImageMediaRepository?> { null }
val LocalImageEditDraft = staticCompositionLocalOf<(SavedImageReference) -> Unit> { {} }
val LocalOpenToolSettings = staticCompositionLocalOf<() -> Unit> { {} }

@Composable
fun SavedImageCard(
    reference: SavedImageReference,
    modifier: Modifier = Modifier,
    onUseForEdit: (() -> Unit)? = null,
    showActions: Boolean = true,
    gallery: List<SavedImageReference>? = emptyList(),
) {
    val repository = LocalImageMediaRepository.current
    val state = remember(reference.mediaId, repository) { NativeImagePresentation(reference.mediaId, repository) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember(reference.mediaId) { mutableStateOf(false) }
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uri = result.data?.data
            if (result.resultCode == Activity.RESULT_OK && uri != null) scope.launch { state.save(context, uri) }
        }
    LaunchedEffect(state) { state.load() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ImagePreview(
            state,
            if (gallery != null) {
                { expanded = true }
            } else {
                null
            },
        )
        if (showActions) {
            ImageActions(state, onUseForEdit, {
                save.launch(
                    createDocumentIntent(state.mime, state.fileName),
                )
            }, { scope.launch { state.share(context) } })
            Text(state.mime, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val bitmap = state.bitmap
    if (expanded && bitmap != null) PhotoGallery(reference, state, gallery.orEmpty()) { expanded = false }
}

@Composable
private fun ImagePreview(
    state: NativeImagePresentation,
    enlarge: (() -> Unit)?,
) {
    val bitmap = state.bitmap
    when {
        bitmap != null ->
            Image(
                bitmap.asImageBitmap(),
                state.fileName,
                contentScale = ContentScale.Fit,
                // A non-interactive thumbnail must not contribute a disabled click action to
                // its parent Media Library card's merged accessibility node.
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp)
                        .then(if (enlarge != null) Modifier.clickable { enlarge() } else Modifier),
            )
        state.error == null ->
            Box(Modifier.fillMaxWidth().heightIn(min = 80.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.semantics { contentDescription = "Loading image" })
            }
    }
    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun ImageActions(
    state: NativeImagePresentation,
    edit: (() -> Unit)?,
    save: () -> Unit,
    share: () -> Unit,
) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (edit != null) {
            TextButton(onClick = edit, enabled = state.bitmap != null, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.gaia_ui_use_for_edit))
            }
        }
        GaiaIconButton(stringResource(R.string.gaia_ui_save_image), Icons.Outlined.Download, save, enabled = state.canExport)
        GaiaIconButton(
            if (state.exporting) "Preparing image…" else "Share image",
            Icons.Outlined.Share,
            share,
            enabled = state.canExport,
        )
    }
}
