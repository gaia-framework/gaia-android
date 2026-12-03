package com.gaiaframework.gaia.feature.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.ui.GaiaCopyButton

data class TranslationText(
    val original: String,
    val translated: String,
) {
    val hasText get() = original.isNotBlank() || translated.isNotBlank()
}

@Composable
fun TranslationTranscript(
    text: TranslationText,
    onClear: (() -> Unit)? = null,
) {
    var confirming by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TranscriptPart(stringResource(R.string.translation_original), text.original, onClear == null)
        TranscriptPart(stringResource(R.string.translation_result), text.translated, onClear == null)
        if (onClear != null) {
            TextButton(onClick = { confirming = true }) { Text(stringResource(R.string.translation_clear)) }
        }
    }
    if (confirming && onClear != null) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(stringResource(R.string.translation_clear_question)) },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    onClear()
                }) { Text(stringResource(R.string.translation_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text(stringResource(android.R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun TranscriptPart(
    label: String,
    text: String,
    active: Boolean,
) {
    if (text.isBlank() && !active) return
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            if (text.isNotBlank()) GaiaCopyButton(text, stringResource(R.string.translation_copy, label))
        }
        Text(text.ifBlank { stringResource(R.string.translation_waiting) }, style = MaterialTheme.typography.bodyLarge)
    }
}
