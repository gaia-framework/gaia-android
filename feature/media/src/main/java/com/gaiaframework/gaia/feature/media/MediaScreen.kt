package com.gaiaframework.gaia.feature.media

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.ui.GaiaDialogContent
import com.gaiaframework.gaia.core.ui.GaiaFilledIconButton
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import com.gaiaframework.gaia.core.ui.LocalImageEditDraft
import com.gaiaframework.gaia.core.ui.SavedImageCard

@Composable
fun MediaScreen(
    viewModel: MediaViewModel = hiltViewModel(),
    initialMediaId: String? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    OpenInitialMedia(initialMediaId, viewModel::onAction)
    LaunchedEffect(state.export) {
        state.export?.let {
            shareExport(context, it)
            viewModel.onAction(MediaAction.ExportHandled)
        }
    }
    MediaLibrary(state, viewModel::onAction)
    state.openingId?.let { id ->
        OpeningMediaDialog(
            state.previewLoading,
            { viewModel.onAction(MediaAction.Open(id)) },
            { viewModel.onAction(MediaAction.CloseDetail) },
        )
    }
    state.selected?.let { MediaDetail(it, state, viewModel::onAction) }
    state.pendingDelete?.let { MediaDeleteConfirmation(it, viewModel::onAction) }
}

@Composable
private fun OpeningMediaDialog(
    loading: Boolean,
    retry: () -> Unit,
    close: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(if (loading) R.string.media_opening else R.string.media_open_failed)) },
        text = if (loading) ({ CircularProgressIndicator() }) else null,
        confirmButton = {
            if (!loading) TextButton(onClick = retry) { Text(stringResource(R.string.gaia_media_try_again)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.gaia_media_close)) } },
    )
}

@Composable
internal fun MediaPreview(
    item: MediaItem,
    modifier: Modifier = Modifier,
) {
    if (item.type == "image") {
        SavedImageCard(item.imageReference(), modifier, showActions = false, gallery = null)
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(item.type.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun MediaDetail(
    item: MediaItem,
    state: MediaUiState,
    onAction: (MediaAction) -> Unit,
) {
    if (state.fullscreen && item.type in FULLSCREEN_MEDIA_TYPES) {
        FullscreenMedia(item, state.previewLoading, state.previewError, onClose = { onAction(MediaAction.ToggleFullscreen) })
        return
    }
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = { onAction(MediaAction.CloseDetail) },
        title = { Text(item.name) },
        text = {
            if (state.previewLoading) {
                CircularProgressIndicator()
            } else {
                MediaDetailBody(item, state, onAction, onCopyPrompt = { copyPrompt(context, it) })
            }
        },
        confirmButton = { TextButton(onClick = { onAction(MediaAction.CloseDetail) }) { Text(stringResource(R.string.gaia_media_close)) } },
    )
}

@Composable
private fun MediaDetailBody(
    item: MediaItem,
    state: MediaUiState,
    onAction: (MediaAction) -> Unit,
    onCopyPrompt: (String) -> Unit,
) {
    val useForEdit = LocalImageEditDraft.current
    GaiaDialogContent {
        ItemFailure(state.itemFailure, onAction)
        state.previewError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        MediaDetailPreview(item, state.items) {
            onAction(MediaAction.CloseDetail)
            useForEdit(item.imageReference())
        }
        Text(mediaFacts(item), style = MaterialTheme.typography.bodySmall)
        item.prompt?.takeIf(String::isNotBlank)?.let { prompt ->
            Text(prompt, maxLines = 5)
            GaiaIconButton(stringResource(R.string.gaia_media_copy_prompt), Icons.Outlined.ContentCopy, { onCopyPrompt(prompt) })
        }
        if (item.type == "video") {
            GaiaIconButton(stringResource(R.string.gaia_media_fullscreen_preview), Icons.Outlined.Fullscreen, {
                onAction(MediaAction.ToggleFullscreen)
            })
        }
        if (item.type != "image") {
            Button(
                onClick = { onAction(MediaAction.Export(item)) },
                enabled = state.activeDownloadId == null,
            ) {
                Text(
                    if (state.activeDownloadId ==
                        item.id
                    ) {
                        stringResource(R.string.gaia_media_preparing)
                    } else {
                        stringResource(R.string.gaia_media_share_or_export)
                    },
                )
            }
        }
        TextButton(onClick = { onAction(MediaAction.RemoveFromLibrary(item)) }, enabled = !state.removing) {
            Text(stringResource(R.string.media_remove_from_library))
        }
        TextButton(onClick = { onAction(MediaAction.RequestDelete(item)) }, enabled = !state.removing) {
            Text(stringResource(R.string.media_delete_permanently), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun ItemFailure(
    failure: MediaItemFailure?,
    onAction: (MediaAction) -> Unit,
) {
    if (failure == null) return
    val message =
        when (failure) {
            MediaItemFailure.EXPORT -> R.string.media_export_failed
            MediaItemFailure.REMOVE -> R.string.media_remove_failed
            MediaItemFailure.DELETE -> R.string.media_delete_failed
            MediaItemFailure.IN_USE -> R.string.media_used_elsewhere
        }
    Text(stringResource(message), color = MaterialTheme.colorScheme.error)
    if (failure != MediaItemFailure.IN_USE) {
        TextButton(onClick = { onAction(MediaAction.RetryItem) }) { Text(stringResource(R.string.gaia_media_try_again)) }
    }
}

@Composable
private fun MediaDetailPreview(
    item: MediaItem,
    collection: List<MediaItem>,
    onUseForEdit: () -> Unit,
) {
    if (item.type == "video") {
        VideoPlayback(item.previewUrl, Modifier.fillMaxWidth().heightIn(min = 220.dp, max = 620.dp))
    } else if (item.type == "image") {
        SavedImageCard(
            item.imageReference(),
            onUseForEdit = onUseForEdit,
            gallery = collection.filter { it.type == "image" }.map { it.imageReference() },
        )
    } else {
        MediaPreview(item, Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 620.dp))
    }
    if (item.type == "audio") AudioPlayback(item.previewUrl)
}

@Composable
private fun FullscreenMedia(
    item: MediaItem,
    loading: Boolean,
    error: String?,
    onClose: () -> Unit,
) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            when {
                loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                error != null -> Text(error, color = Color.White, modifier = Modifier.align(Alignment.Center))
                else -> VideoPlayback(item.previewUrl, Modifier.fillMaxSize())
            }
            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                GaiaFilledIconButton(
                    stringResource(R.string.gaia_media_close_preview),
                    Icons.Outlined.Close,
                    onClose,
                    Modifier.align(Alignment.TopEnd).padding(16.dp),
                )
            }
        }
    }
}

@Composable
private fun VideoPlayback(
    url: String?,
    modifier: Modifier = Modifier,
) {
    if (url == null) {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.Center,
        ) { Text(stringResource(R.string.gaia_media_video_preview_unavailable)) }
        return
    }
    var videoView by remember(url) { mutableStateOf<VideoView?>(null) }
    DisposableEffect(url) {
        onDispose {
            videoView?.stopPlayback()
            videoView = null
        }
    }
    key(url) {
        AndroidView(
            factory = { context ->
                VideoView(context).apply {
                    setMediaController(MediaController(context).also { it.setAnchorView(this) })
                    setVideoURI(Uri.parse(url))
                    setOnPreparedListener { it.isLooping = false }
                    videoView = this
                }
            },
            modifier = modifier,
        )
    }
}

@Composable
private fun AudioPlayback(url: String?) {
    val playback = remember(url) { AudioPreviewPlayer() }
    DisposableEffect(playback) {
        onDispose { playback.dispose() }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(
            onClick = { url?.let(playback::toggle) },
            enabled = url != null && !playback.preparing,
        ) {
            Text(
                when {
                    playback.preparing -> "Preparing…"
                    playback.playing -> "Pause audio"
                    else -> "Play audio"
                },
            )
        }
        playback.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun MediaDeleteConfirmation(
    item: MediaItem,
    onAction: (MediaAction) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { onAction(MediaAction.DismissDelete) },
        title = { Text(stringResource(R.string.gaia_media_delete_media_2)) },
        text = { Text(stringResource(R.string.gaia_media_value_will_be_permanently_deleted, item.name)) },
        confirmButton = {
            TextButton(onClick = {
                onAction(MediaAction.ConfirmDelete)
            }) { Text(stringResource(R.string.gaia_media_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
            TextButton(
                onClick = { onAction(MediaAction.DismissDelete) },
            ) { Text(stringResource(R.string.gaia_media_cancel)) }
        },
    )
}

private fun mediaFacts(item: MediaItem): String =
    listOfNotNull(
        item.origin?.replaceFirstChar(Char::uppercase),
        item.format?.uppercase(),
        item.width?.let { width -> item.height?.let { "$width×$it" } },
        item.durationSeconds?.let { "${it.toInt()} seconds" },
        item.fileSize?.let { "${it / 1024} KB" },
        item.generationModel,
    ).joinToString(" · ")

private fun shareExport(
    context: Context,
    export: MediaExport,
) {
    val uri = Uri.parse(export.contentUri)
    val intent =
        Intent(Intent.ACTION_SEND)
            .setType(export.mimeType)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "Share ${export.fileName}"))
}

private fun copyPrompt(
    context: Context,
    prompt: String,
) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("GAIA media prompt", prompt))
}

// Saved images use SavedImageCard's authenticated native viewer, never a raw Coil URL.
private val FULLSCREEN_MEDIA_TYPES = setOf("video")

@Composable
private fun OpenInitialMedia(
    id: String?,
    onAction: (MediaAction) -> Unit,
) {
    LaunchedEffect(id) { id?.let { onAction(MediaAction.Open(it)) } }
}
