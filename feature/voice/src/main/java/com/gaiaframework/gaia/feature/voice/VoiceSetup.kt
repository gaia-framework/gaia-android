package com.gaiaframework.gaia.feature.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaExpandableTextField
import com.gaiaframework.gaia.core.ui.TeamChoicePicker
import com.gaiaframework.gaia.core.ui.voice.CallVoicePicker
import com.gaiaframework.gaia.core.ui.voice.LiveDelegationPicker
import com.gaiaframework.gaia.core.ui.voice.LiveModelHint
import com.gaiaframework.gaia.core.ui.voice.LocalVoiceSubagentInspector

/** Setup choices are presentation state; starting a session still uses the call owner's permission flow. */
@Composable
fun VoiceSetup(
    state: VoiceUiState,
    onAction: (VoiceAction) -> Unit,
    start: (VoiceSessionMode) -> Unit,
) {
    var translation by rememberSaveable { mutableStateOf(state.completedTranslation != null) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PrimaryTabRow(selectedTabIndex = if (translation) 1 else 0) {
            Tab(!translation, onClick = { translation = false }, text = { Text(stringResource(R.string.gaia_voice_call)) })
            Tab(translation, onClick = { translation = true }, text = { Text(stringResource(R.string.gaia_voice_translate)) })
        }
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        GaiaCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (translation) {
                    TranslationSetup(state, onAction)
                } else {
                    CallSetup(state, onAction)
                }
            }
        }
        if (!translation || state.hasTranslationProvider) LaunchControls(state, translation, start)
    }
}

@Composable
private fun LaunchControls(
    state: VoiceUiState,
    translation: Boolean,
    start: (VoiceSessionMode) -> Unit,
) {
    val mode = if (translation) VoiceSessionMode.Translation else VoiceSessionMode.Call
    val problem = state.startError(mode)
    val ready = !state.loading && problem == null
    if (problem != null && state.shouldShowStartProblem(translation, problem)) {
        Text(problem, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Button(onClick = { start(mode) }, enabled = ready, modifier = Modifier.fillMaxWidth()) {
        Icon(if (translation) Icons.Outlined.Translate else Icons.Outlined.Call, null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (translation) R.string.gaia_voice_live_translation else R.string.gaia_voice_start_voice_call))
    }
    if (!translation) {
        InlineCallButton(ready, state.conversationId.isNotBlank()) { start(VoiceSessionMode.Inline) }
    }
}

private fun VoiceUiState.shouldShowStartProblem(
    translation: Boolean,
    problem: String,
): Boolean = !loading && problem != error && (translation || models.isNotEmpty())

@Composable
private fun InlineCallButton(
    ready: Boolean,
    hasConversation: Boolean,
    start: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = start, enabled = ready && hasConversation, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.gaia_voice_call_in_a_conversation))
        }
        if (ready && !hasConversation) {
            Text(
                stringResource(R.string.gaia_voice_inline_call_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CallSetup(
    state: VoiceUiState,
    onAction: (VoiceAction) -> Unit,
) {
    var advanced by rememberSaveable { mutableStateOf(false) }
    Text(stringResource(R.string.gaia_voice_call_settings), style = MaterialTheme.typography.titleMedium)
    if (!state.loading && state.models.isEmpty()) {
        Text(stringResource(R.string.gaia_voice_no_models), style = MaterialTheme.typography.bodyMedium)
        return
    }
    VoiceChoice(
        "Provider",
        state.selectedProvider,
        state.models
            .map { it.provider }
            .distinct()
            .map { it to providerLabel(it) },
    ) {
        onAction(VoiceAction.SelectProvider(it))
    }
    VoiceChoice(
        "Model",
        state.selectedModel,
        state.models.filter { it.provider == state.selectedProvider }.map { it.providerModel to it.displayName },
    ) { onAction(VoiceAction.SelectModel(it)) }
    CallVoicePicker(state.model, state.selectedVoice) { onAction(VoiceAction.SelectVoice(it)) }
    LiveDelegationPicker(state.model, state.delegationMode) { onAction(VoiceAction.SelectDelegation(it)) }
    VoiceTeamChoice(state, onAction)
    LiveModelHint(state.model)
    TextButton(onClick = { advanced = !advanced }) {
        val label = if (advanced) R.string.gaia_voice_hide_advanced_call_options else R.string.gaia_voice_advanced_call_options
        Text(stringResource(label))
    }
    if (advanced) {
        GaiaExpandableTextField(
            state.instructions,
            { onAction(VoiceAction.InstructionsChanged(it)) },
            label = stringResource(R.string.gaia_voice_realtime_instructions),
            enabled = !state.loading,
        )
        OutlinedTextField(
            state.conversationId,
            { onAction(VoiceAction.ConversationChanged(it)) },
            label = { Text(stringResource(R.string.gaia_voice_conversation_id_for_inline_call)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun providerLabel(provider: String): String =
    when (provider) {
        "azure" -> "Azure"
        "openai" -> "OpenAI"
        "xai" -> "xAI"
        "google" -> "Google"
        "meta" -> "Meta"
        else -> provider
    }

@Composable
private fun TranslationSetup(
    state: VoiceUiState,
    onAction: (VoiceAction) -> Unit,
) {
    state.completedTranslation?.let { text -> TranslationTranscript(text) { onAction(VoiceAction.ClearTranslation) } }

    Text(stringResource(R.string.gaia_voice_live_translation), style = MaterialTheme.typography.titleMedium)
    if (!state.hasTranslationProvider) {
        if (!state.loading) {
            Text(stringResource(R.string.gaia_voice_translation_unavailable), style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    Text(stringResource(R.string.gaia_voice_translate_a_conversation_with_openai), style = MaterialTheme.typography.bodyMedium)
    VoiceChoice("Translation target language", state.targetLanguage, translationLanguages) {
        onAction(VoiceAction.TargetLanguageChanged(it))
    }
    VoiceSetupToggle("Noise reduction", state.noiseReductionEnabled) { onAction(VoiceAction.NoiseReductionChanged(it)) }
    VoiceSetupToggle("Play translated audio", state.playTranslatedAudio) { onAction(VoiceAction.PlayTranslationChanged(it)) }
}

@Composable
private fun VoiceChoice(
    label: String,
    selected: String,
    choices: List<Pair<String, String>>,
    onSelect: (String) -> Unit,
) {
    GaiaChoicePicker(
        label,
        selected,
        choices.distinctBy { it.first }.map { (id, title) -> GaiaChoice(id, title) },
        onSelect = onSelect,
    )
}

@Composable
private fun VoiceSetupToggle(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked, onCheckedChange = null)
    }
}

private val translationLanguages =
    listOf(
        "es" to "Spanish",
        "zh" to "Chinese",
        "en" to "English",
        "fr" to "French",
        "de" to "German",
        "hi" to "Hindi",
        "id" to "Indonesian",
        "it" to "Italian",
        "ja" to "Japanese",
        "ko" to "Korean",
        "pt" to "Portuguese",
        "ru" to "Russian",
        "vi" to "Vietnamese",
    )

@Composable
private fun VoiceTeamChoice(
    state: VoiceUiState,
    onAction: (VoiceAction) -> Unit,
) {
    if (LocalVoiceSubagentInspector.current == null) return
    if (state.canChooseTeam) {
        VoiceSetupToggle("Use Agent Teams", state.teamSelected) { onAction(VoiceAction.SelectTeam(it)) }
        if (state.teamSelected) {
            TeamChoicePicker(
                state.teamCatalog
                    ?.presets
                    .orEmpty()
                    .filter { it.projectId == null },
                state.teamPresetId,
                true,
            ) {
                onAction(VoiceAction.SelectTeam(true, it.presetId))
            }
            Text("Specialists share a plan. Extra model calls may increase usage.")
        }
    }
}
