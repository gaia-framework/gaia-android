package com.gaiaframework.gaia.feature.speech

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.model.SpeechClip
import com.gaiaframework.gaia.core.model.SpeechVoice
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaExpandableTextField
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import kotlinx.coroutines.launch

@Composable
fun SpeechScreen(
    modifier: Modifier = Modifier,
    viewModel: SpeechViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var renameClip by remember { mutableStateOf<SpeechClip?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var deleteClip by remember { mutableStateOf<SpeechClip?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { SpeechHeader() }
        item { SpeechEditor(state, viewModel::onAction) }
        item { VoicePicker(state.voices, state.selectedVoiceId, viewModel::onAction) }
        item { SpeechGenerationActions(state, viewModel::onAction) }
        state.errorMessage?.let { message -> item { ErrorCard(message) } }
        if (state.isLoading) item { CircularProgressIndicator(modifier = Modifier.padding(20.dp)) }
        item { ClipHistoryHeader(state.clips.isNotEmpty(), onClear = { confirmClear = true }) }
        if (!state.isLoading && state.clips.isEmpty()) {
            item { SpeechClipsEmptyState() }
        } else {
            items(state.clips, key = SpeechClip::id) { clip ->
                SpeechClipCard(
                    clip = clip,
                    onPlay = { viewModel.onAction(SpeechAction.Play(clip.id)) },
                    onRename = { renameClip = clip },
                    onShare = { scope.launch { viewModel.prepareExport(clip.id)?.let { shareClip(context, it) } } },
                    onDelete = { deleteClip = clip },
                )
            }
        }
    }
    SpeechClipDialogs(renameClip, deleteClip, confirmClear, viewModel::onAction) {
        renameClip = null
        deleteClip = null
        confirmClear = false
    }
}

@Composable
private fun SpeechClipsEmptyState() {
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.gaia_speech_no_speech_clips_yet), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.gaia_speech_clip_privacy_description))
        }
    }
}

@Composable
private fun SpeechHeader() {
    Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
        GaiaHeading(stringResource(R.string.gaia_speech_speech))
        Text(stringResource(R.string.gaia_speech_turn_text_into_speech), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SpeechEditor(
    state: SpeechUiState,
    onAction: (SpeechAction) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GaiaExpandableTextField(
            value = state.text,
            onValueChange = { onAction(SpeechAction.SetText(it)) },
            label = stringResource(R.string.gaia_speech_text_to_speak),
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.isGenerating,
        )
        GaiaExpandableTextField(
            value = state.instructions,
            onValueChange = { onAction(SpeechAction.SetInstructions(it)) },
            label = stringResource(R.string.gaia_speech_delivery_instructions_optional),
            enabled = !state.isGenerating,
        )
        SpeechModelPicker(state, onAction)
    }
}

@Composable
private fun SpeechGenerationActions(
    state: SpeechUiState,
    onAction: (SpeechAction) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Button(
            onClick = { onAction(SpeechAction.Generate) },
            enabled = state.text.isNotBlank() && state.selectedVoiceId != null && !state.isGenerating,
        ) {
            Text(
                if (state.isGenerating) {
                    stringResource(
                        R.string.gaia_speech_generating,
                    )
                } else {
                    stringResource(R.string.gaia_speech_generate_and_play)
                },
            )
        }
        if (state.isGenerating) {
            OutlinedButton(onClick = {
                onAction(SpeechAction.CancelGeneration)
            }) { Text(stringResource(R.string.gaia_speech_cancel_generation)) }
        }
        OutlinedButton(onClick = {
            onAction(SpeechAction.Stop)
        }, enabled = state.playbackActive) { Text(stringResource(R.string.gaia_speech_stop_playback)) }
    }
}

@Composable
private fun SpeechModelPicker(
    state: SpeechUiState,
    onAction: (SpeechAction) -> Unit,
) {
    GaiaChoicePicker(
        "Speech model",
        state.model,
        listOf(GaiaChoice("", "Provider default")) + state.availableModels.map { GaiaChoice(it.id, it.displayName, it.id) },
        enabled = !state.isGenerating,
    ) { onAction(SpeechAction.SetModel(it)) }
}

@Composable
private fun VoicePicker(
    voices: List<SpeechVoice>,
    selectedId: String?,
    onAction: (SpeechAction) -> Unit,
) {
    val provider = voices.firstOrNull { it.id == selectedId }?.provider ?: voices.firstOrNull()?.provider
    val providerVoices = voices.filter { it.provider == provider }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        VoiceProviderPicker(voices, provider, onAction)
        Column(Modifier.padding(horizontal = 20.dp)) {
            GaiaChoicePicker("Voice", selectedId.orEmpty(), providerVoices.map { GaiaChoice(it.id, it.name, it.provider) }) {
                onAction(SpeechAction.SelectVoice(it))
            }
        }
    }
}

@Composable
private fun VoiceProviderPicker(
    voices: List<SpeechVoice>,
    selectedProvider: String?,
    onAction: (SpeechAction) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = Modifier.padding(horizontal = 20.dp)) {
        OutlinedButton(onClick = { expanded = true }, enabled = voices.isNotEmpty()) {
            Text(stringResource(R.string.gaia_speech_voice_provider_value, selectedProvider ?: "Choose a provider"))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            voices.distinctBy { it.provider }.forEach { firstVoice ->
                DropdownMenuItem(
                    text = { Text(firstVoice.provider) },
                    onClick = {
                        onAction(SpeechAction.SelectVoice(firstVoice.id))
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun ErrorCard(message: String) {
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(16.dp))
    }
}

@Composable
private fun ClipHistoryHeader(
    hasClips: Boolean,
    onClear: () -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(R.string.gaia_speech_recent_clips), style = MaterialTheme.typography.titleLarge)
        if (hasClips) TextButton(onClick = onClear) { Text(stringResource(R.string.gaia_speech_clear)) }
    }
}

@Composable
private fun SpeechClipCard(
    clip: SpeechClip,
    onPlay: () -> Unit,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(clip.displayName, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.gaia_speech_clip_voice_provider, clip.voiceName, clip.provider),
                style = MaterialTheme.typography.labelMedium,
            )
            Text(clip.textPreview)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                GaiaIconButton(stringResource(R.string.gaia_speech_play_clip), Icons.AutoMirrored.Outlined.VolumeUp, onPlay)
                GaiaIconButton(stringResource(R.string.gaia_speech_rename_clip), Icons.Outlined.Edit, onRename)
                GaiaIconButton(stringResource(R.string.gaia_speech_share_clip), Icons.Outlined.Share, onShare)
                GaiaIconButton(stringResource(R.string.gaia_speech_delete_clip), Icons.Outlined.DeleteOutline, onDelete)
            }
        }
    }
}

private fun shareClip(
    context: android.content.Context,
    clip: SpeechClip,
) {
    val intent =
        Intent(Intent.ACTION_SEND).apply {
            type = clip.mimeType
            putExtra(Intent.EXTRA_STREAM, Uri.parse(clip.exportUri))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    context.startActivity(Intent.createChooser(intent, "Share GAIA speech clip"))
}
