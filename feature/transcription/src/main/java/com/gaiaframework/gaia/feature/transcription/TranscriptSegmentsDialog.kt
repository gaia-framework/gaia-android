package com.gaiaframework.gaia.feature.transcription

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.gaia.core.model.TranscriptSegment
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import java.util.Locale

@Composable
internal fun TranscriptSegmentsDialog(
    segments: List<TranscriptSegment>,
    close: () -> Unit,
) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier
                .padding(16.dp)
                .widthIn(max = 720.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.9f),
        ) {
            Column(Modifier.safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GaiaIconButton(stringResource(R.string.transcription_close_segments), Icons.Outlined.Close, close)
                    Text(stringResource(R.string.transcription_segments), style = MaterialTheme.typography.titleMedium)
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    itemsIndexed(segments) { _, segment ->
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            Text(segmentLabel(segment), style = MaterialTheme.typography.labelMedium)
                            Text(segment.text)
                        }
                    }
                }
            }
        }
    }
}

private fun segmentLabel(segment: TranscriptSegment): String =
    listOfNotNull(
        segment.speaker,
        segment.startSeconds?.let { start -> segment.endSeconds?.let { "${transcriptTime(start)}–${transcriptTime(it)}" } },
    ).joinToString(" · ")

private fun transcriptTime(seconds: Double): String {
    val whole = seconds.toLong().coerceAtLeast(0)
    return String.format(Locale.ROOT, "%02d:%02d:%02d", whole / 3600, whole / 60 % 60, whole % 60)
}
