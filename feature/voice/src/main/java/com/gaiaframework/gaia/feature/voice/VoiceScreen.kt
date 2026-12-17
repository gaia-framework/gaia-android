package com.gaiaframework.gaia.feature.voice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.ui.companion.VoiceCompanion
import com.gaiaframework.gaia.core.ui.voice.LiveVoicePanel
import com.gaiaframework.gaia.core.ui.voice.LocalVoiceSubagentInspector
import com.gaiaframework.gaia.core.ui.voice.TrackingReviewDialog

@Composable
fun VoiceScreen(
    viewModel: VoiceViewModel,
    modifier: Modifier = Modifier,
    autoStartGeneration: Long? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val session by viewModel.sessionState.collectAsStateWithLifecycle()
    TrackingReviewDialog(session, session.conversationId, viewModel::onVoiceControl)
    val review by viewModel.reviewState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var consumedAutoStartGeneration by rememberSaveable { mutableStateOf<Long?>(null) }
    val start = rememberVoiceStart(viewModel::onAction)
    LaunchedEffect(autoStartGeneration, state.loading) {
        val generation = autoStartGeneration

        if (generation != null && generation != consumedAutoStartGeneration && !state.loading) {
            consumedAutoStartGeneration = generation
            if (state.startError(VoiceSessionMode.Call) == null) start(VoiceSessionMode.Call)
        }
    }
    LaunchedEffect(state.export) {
        state.export?.let { export ->
            shareTranslation(context, export)
            viewModel.onAction(VoiceAction.ExportHandled)
        }
    }
    VoiceScreenContent(state, session, review, viewModel, start, modifier)
}

@Suppress("LongParameterList")
@Composable
private fun VoiceScreenContent(
    state: VoiceUiState,
    session: VoiceSessionState,
    review: VoiceReviewState,
    viewModel: VoiceViewModel,
    start: (VoiceSessionMode) -> Unit,
    modifier: Modifier,
) {
    val activeLive = session.live && session.connection !in setOf(VoiceConnectionState.IDLE, VoiceConnectionState.FAILED)
    val screenModifier = if (activeLive) modifier else modifier.verticalScroll(rememberScrollState())
    Column(
        modifier = screenModifier.fillMaxSize().imePadding().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (!activeLive) {
            GaiaHeading(stringResource(R.string.gaia_voice_voice))
            Text(
                stringResource(R.string.gaia_voice_call_gaia_or_translate_a_conversation),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.error?.let {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                TextButton(onClick = { viewModel.onAction(VoiceAction.ClearError) }) { Text(stringResource(R.string.gaia_voice_dismiss)) }
            }
        }

        if (session.connection in setOf(VoiceConnectionState.IDLE, VoiceConnectionState.FAILED)) {
            VoiceSetup(state, viewModel::onAction, start)
        }

        if (session.live) {
            LiveVoicePanel(
                session,
                review,
                viewModel::onVoiceControl,
                viewModel::onReviewAction,
                modifier = if (activeLive) Modifier.weight(1f) else Modifier,
                scrollContent = activeLive,
            )
        } else if (session.connection != VoiceConnectionState.IDLE) {
            ActiveVoiceSession(session, state.isExporting, viewModel::onAction)
        }
    }
}

@Composable
private fun ActiveVoiceSession(
    session: VoiceSessionState,
    isExporting: Boolean,
    onAction: (VoiceAction) -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(session.mode.name, style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(
                    R.string.gaia_voice_session_status,
                    session.connection.name.lowercase(),
                    formatDuration(session.durationSeconds),
                ),
            )
            VoiceCompanion(session)
            AudioLevels(session)
            session.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (session.mode == VoiceSessionMode.Translation) {
                TranslationTranscript(TranslationText(session.sourceTranscript, session.translatedTranscript))
            } else {
                Transcript("GAIA", session.transcript)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onAction(VoiceAction.SetMuted(!session.muted)) }) {
                    Text(if (session.muted) stringResource(R.string.gaia_voice_unmute) else stringResource(R.string.gaia_voice_mute))
                }
                Button(onClick = { onAction(VoiceAction.Stop) }) { Text(stringResource(R.string.gaia_voice_end_session)) }
            }

            if (session.mode == VoiceSessionMode.Translation && session.hasTranslationAudio) {
                TextButton(
                    onClick = { onAction(VoiceAction.ExportTranslation) },
                    enabled = !isExporting,
                ) {
                    Text(
                        if (isExporting) {
                            stringResource(
                                R.string.gaia_voice_preparing_audio,
                            )
                        } else {
                            stringResource(R.string.gaia_voice_share_translated_audio)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioLevels(session: VoiceSessionState) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.gaia_voice_microphone), style = MaterialTheme.typography.labelSmall)
        LinearProgressIndicator(progress = { session.inputLevel }, modifier = Modifier.fillMaxWidth())
        if (session.mode == VoiceSessionMode.Translation) {
            Text(stringResource(R.string.gaia_voice_translation_audio), style = MaterialTheme.typography.labelSmall)
            LinearProgressIndicator(progress = { session.outputLevel }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Transcript(
    label: String,
    value: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Text(value.ifBlank { "Listening…" }, style = MaterialTheme.typography.bodyLarge)
    }
}

private fun formatDuration(seconds: Long): String = "%d:%02d".format(seconds / 60, seconds % 60)

private fun shareTranslation(
    context: android.content.Context,
    export: MediaExport,
) {
    val intent =
        Intent(Intent.ACTION_SEND)
            .setType(export.mimeType)
            .putExtra(Intent.EXTRA_STREAM, Uri.parse(export.contentUri))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(intent, "Share translated audio"))
}

@Composable
private fun rememberVoiceStart(onAction: (VoiceAction) -> Unit): (VoiceSessionMode) -> Unit {
    val context = LocalContext.current
    val supportsSubagents = LocalVoiceSubagentInspector.current != null
    var pendingMode by remember { mutableStateOf<VoiceSessionMode?>(null) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val mode = pendingMode
            pendingMode = null

            if (granted && mode != null) onAction(VoiceAction.Start(mode, supportsSubagents))
        }
    DisposableEffect(Unit) {
        onDispose {
            pendingMode = null
            onAction(VoiceAction.LeaveScreen)
        }
    }

    return { mode ->
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            onAction(VoiceAction.Start(mode, supportsSubagents))
        } else {
            pendingMode = mode
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
}
