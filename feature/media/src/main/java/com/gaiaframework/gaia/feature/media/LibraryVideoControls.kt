package com.gaiaframework.gaia.feature.media

import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun LibraryVideoControls(
    view: VideoView,
    duration: Int,
    modifier: Modifier = Modifier,
) {
    var position by remember(view) { mutableIntStateOf(0) }
    var playing by remember(view) { mutableStateOf(false) }
    var seeking by remember(view) { mutableStateOf(false) }
    LaunchedEffect(view) {
        while (true) {
            playing = view.isPlaying
            if (!seeking) position = view.currentPosition.coerceIn(0, duration)
            delay(if (playing) 200L else 400L)
        }
    }
    val seekLabel = stringResource(R.string.media_seek_playback)
    val elapsed = playbackTime(position)
    val total = playbackTime(duration)
    val seekState = stringResource(R.string.media_seek_state, elapsed, total)
    Row(
        modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.68f)).padding(end = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = {
            if (view.isPlaying) view.pause() else view.start()
            playing = view.isPlaying
        }) {
            Icon(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                stringResource(if (playing) R.string.media_pause_playback else R.string.media_play_playback),
                tint = Color.White,
            )
        }
        Slider(
            value = position.toFloat(),
            valueRange = 0f..duration.toFloat(),
            onValueChange = {
                seeking = true
                position = it.toInt()
            },
            onValueChangeFinished = {
                view.seekTo(position)
                seeking = false
            },
            modifier =
                Modifier.weight(1f).semantics {
                    contentDescription = seekLabel
                    stateDescription = seekState
                },
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White),
        )
        Text("$elapsed / $total", color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
}

private fun playbackTime(milliseconds: Int): String {
    val seconds = milliseconds / 1000
    return (seconds / 60).toString() + ":" + (seconds % 60).toString().padStart(2, '0')
}
