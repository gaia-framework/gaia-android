package com.gaiaframework.gaia.feature.transcription

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.GaiaExpandableTextField

@Composable
internal fun TranscriptionOptionsContent(
    state: TranscriptionUiState,
    onAction: (TranscriptionAction) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TextButton({
            expanded = !expanded
        }) { Text(stringResource(if (expanded) R.string.transcription_hide_options else R.string.transcription_options)) }
        if (expanded) {
            val edit: (TranscriptionForm) -> Unit = { onAction(TranscriptionAction.Edit(it)) }
            ContextOptions(state, edit)
            AnnotationOptions(state, edit)
            if (state.form.live) {
                LiveOptions(state, edit)
            } else if (state.model?.modes?.containsAll(listOf("file", "file-stream")) == true) {
                TranscriptToggle(
                    stringResource(R.string.transcription_stream_file),
                    state.form.streamFile && !state.requiresCompletedFile,
                    !state.busy && !state.requiresCompletedFile,
                ) {
                    edit(state.form.copy(streamFile = it))
                }
            }
        }
    }
}

@Composable
private fun ContextOptions(
    state: TranscriptionUiState,
    edit: (TranscriptionForm) -> Unit,
) {
    val settings = state.model?.settings.orEmpty()
    if ("prompt" in settings) {
        GaiaExpandableTextField(
            state.form.prompt,
            { edit(state.form.copy(prompt = it)) },
            stringResource(R.string.transcription_prompt),
            enabled = !state.busy,
        )
    }
    if ("keywords" in settings) {
        OutlinedTextField(
            state.form.keywords,
            { edit(state.form.copy(keywords = it)) },
            label = { Text(stringResource(R.string.transcription_keywords)) },
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if ("languages" in settings) LanguageOptions(state, edit)
}

@Composable
private fun LanguageOptions(
    state: TranscriptionUiState,
    edit: (TranscriptionForm) -> Unit,
) {
    val languages = state.model?.languages.orEmpty()
    if (languages.isNotEmpty() && state.model?.languageHintMode == "single") {
        GaiaChoicePicker(
            stringResource(R.string.transcription_language),
            state.form.languages,
            listOf(GaiaChoice("", stringResource(R.string.transcription_auto))) + languages.map { GaiaChoice(it.code, it.name, it.code) },
            enabled = !state.busy,
        ) { edit(state.form.copy(languages = it)) }
    } else {
        OutlinedTextField(
            state.form.languages,
            { edit(state.form.copy(languages = it)) },
            label = { Text(stringResource(R.string.transcription_languages)) },
            enabled = !state.busy,
            modifier = Modifier.fillMaxWidth(),
            supportingText = { Text(stringResource(R.string.transcription_languages_hint)) },
        )
    }
}

@Composable
private fun AnnotationOptions(
    state: TranscriptionUiState,
    edit: (TranscriptionForm) -> Unit,
) {
    val settings = state.model?.settings.orEmpty()
    if ("mode" in
        settings
    ) {
        TranscriptToggle(
            stringResource(R.string.transcription_smart),
            state.form.smart,
            !state.busy,
        ) { edit(state.form.copy(smart = it)) }
    }
    if ("timestamps" in settings) {
        val label =
            if (state.model?.timestampGranularity ==
                "turn"
            ) {
                R.string.transcription_turn_timestamps
            } else {
                R.string.transcription_word_timestamps
            }
        TranscriptToggle(stringResource(label), state.form.timestamps, !state.busy) {
            edit(
                state.form.copy(
                    timestamps = it,
                    diarization =
                        state.form.diarization && (it || state.model?.diarizationRequiresTimestamps != true),
                ),
            )
        }
    }
    if ("diarization" in settings) {
        TranscriptToggle(stringResource(R.string.transcription_speakers), state.form.diarization, !state.busy) {
            edit(
                state.form.copy(
                    diarization = it,
                    timestamps =
                        state.form.timestamps || (it && state.model?.diarizationRequiresTimestamps == true),
                ),
            )
        }
    }
}

@Composable
private fun LiveOptions(
    state: TranscriptionUiState,
    edit: (TranscriptionForm) -> Unit,
) {
    val model = state.model ?: return
    if (model.delays.isNotEmpty()) {
        GaiaChoicePicker(
            stringResource(R.string.transcription_delay),
            state.form.delay,
            listOf(GaiaChoice("", stringResource(R.string.transcription_default))) + model.delays.map { GaiaChoice(it, it) },
            enabled = !state.busy,
        ) {
            edit(state.form.copy(delay = it))
        }
    }
    if (model.turnDetections.isNotEmpty()) {
        GaiaChoicePicker(
            stringResource(R.string.transcription_turns),
            state.form.turnDetection,
            listOf(GaiaChoice("", stringResource(R.string.transcription_default))) +
                model.turnDetections.map {
                    GaiaChoice(it, stringResource(if (it == "manual") R.string.transcription_manual else R.string.transcription_automatic))
                },
            enabled = !state.busy,
        ) { edit(state.form.copy(turnDetection = it)) }
    }
}

@Composable
internal fun TranscriptToggle(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange, enabled = enabled)
        Text(label, Modifier.weight(1f))
    }
}
