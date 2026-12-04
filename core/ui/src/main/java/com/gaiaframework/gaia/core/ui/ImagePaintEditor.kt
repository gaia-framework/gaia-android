package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.gaiaframework.gaia.core.model.MaskStroke
import com.gaiaframework.gaia.core.model.SavedImageReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class PaintMode(
    val label: Int,
) {
    BRUSH(R.string.paint_brush),
    ERASE(R.string.paint_erase),
    MOVE(R.string.paint_move),
}

internal class PaintEditorState(
    initial: List<MaskStroke>,
) {
    var strokes by mutableStateOf(initial)
    var mode by mutableStateOf(PaintMode.BRUSH)
    var radius by mutableFloatStateOf(0.035f)
    var working by mutableStateOf(false)
    var source by mutableStateOf<PaintSource?>(null)
    var error by mutableStateOf<Int?>(null)

    fun finish(stroke: MaskStroke) {
        strokes = strokes + stroke
        error = null
    }

    suspend fun apply(onApply: (ByteArray, List<MaskStroke>) -> Unit) {
        val image = source ?: return
        if (working) return
        working = true
        val captured = strokes
        try {
            val png = withContext(Dispatchers.Default) { renderEditMask(image.width, image.height, captured) }
            if (png == null) error = R.string.paint_empty else onApply(png, captured)
        } finally {
            working = false
        }
    }
}

@Composable
fun ImagePaintEditor(
    source: SavedImageReference,
    pixelLimit: Int,
    onDismiss: () -> Unit,
    editor: String? = null,
    onApply: (ByteArray, List<MaskStroke>) -> Unit,
) {
    val state = retain(source.mediaId) { PaintEditorState(source.paintedDraft?.strokes.orEmpty()) }
    val scope = rememberCoroutineScope()
    LoadPaintSource(source, pixelLimit, state)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        PaintSystemBars()
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(stringResource(R.string.paint_title), style = MaterialTheme.typography.titleLarge)
                PaintBoundaryHint(editor)
                val frame = state.source
                if (frame != null) {
                    PaintWorkspace(frame, state, Modifier.weight(1f))
                } else if (state.error == null) {
                    CircularProgressIndicator()
                }
                state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.paint_cancel)) }
                    Button(
                        enabled = !state.working && frame != null && state.strokes.any { !it.erase },
                        onClick = { scope.launch { state.apply(onApply) } },
                    ) { Text(stringResource(R.string.paint_apply)) }
                }
            }
        }
    }
}

@Composable
private fun PaintWorkspace(
    frame: PaintSource,
    state: PaintEditorState,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        if (maxWidth >= 480.dp && maxWidth > maxHeight) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PaintSurface(frame.preview, state, Modifier.weight(1f).fillMaxSize())
                PaintControls(state, Modifier.width(200.dp))
            }
        } else {
            val controlsHeight = maxHeight * 0.45f
            Column(Modifier.fillMaxSize()) {
                PaintSurface(frame.preview, state, Modifier.fillMaxWidth().weight(1f))
                PaintControls(state, Modifier.heightIn(max = controlsHeight))
            }
        }
    }
}

@Composable
private fun PaintControls(
    state: PaintEditorState,
    modifier: Modifier,
) {
    Column(modifier.verticalScroll(rememberScrollState())) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PaintMode.entries.forEach { mode ->
                FilterChip(
                    selected = state.mode == mode,
                    enabled = !state.working,
                    onClick = { state.mode = mode },
                    label = { Text(stringResource(mode.label)) },
                )
            }
            TextButton(onClick = { state.strokes = state.strokes.dropLast(1) }, enabled = state.strokes.isNotEmpty() && !state.working) {
                Text(stringResource(R.string.paint_undo))
            }
        }
        if (state.mode == PaintMode.MOVE) {
            Text(stringResource(R.string.paint_move_hint), style = MaterialTheme.typography.bodySmall)
        } else {
            Text(stringResource(R.string.paint_gesture_hint), style = MaterialTheme.typography.bodySmall)
            val label = stringResource(R.string.paint_size)
            Text(label, style = MaterialTheme.typography.labelMedium)
            Slider(
                value = state.radius,
                onValueChange = { state.radius = it },
                valueRange = 0.005f..0.15f,
                enabled = !state.working,
                modifier = Modifier.semantics { contentDescription = label },
            )
        }
    }
}

@Composable
fun PaintBoundaryHint(editor: String?) {
    if (editor?.startsWith("openai/gpt-image-", ignoreCase = true) == true) {
        Text(stringResource(R.string.paint_gpt_boundary), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun LoadPaintSource(
    source: SavedImageReference,
    pixelLimit: Int,
    state: PaintEditorState,
) {
    val repository = LocalImageMediaRepository.current
    LaunchedEffect(source.mediaId, repository) {
        if (state.source != null) return@LaunchedEffect
        try {
            val original = checkNotNull(repository).original(source.mediaId)
            state.source = withContext(Dispatchers.Default) { decodePaintSource(original.bytes, pixelLimit) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: UnsupportedPaintImage) {
            state.error = R.string.paint_static_image
        } catch (_: Exception) {
            state.error = R.string.paint_image_unavailable
        }
    }
}

@Composable
private fun PaintSystemBars() {
    val view = LocalView.current
    val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}
