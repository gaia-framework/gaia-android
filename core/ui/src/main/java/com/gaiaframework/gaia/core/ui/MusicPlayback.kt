package com.gaiaframework.gaia.core.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun GeneratedMusicCard(mediaId: String) {
    Column {
        Text(
            stringResource(R.string.gaia_ui_generated_music),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MusicPlayback(mediaId, null)
            LocalOpenSavedMedia.current?.let { open ->
                TextButton(onClick = { open(mediaId) }) { Text(stringResource(R.string.gaia_ui_music_details)) }
            }
        }
    }
}

/** Open the authenticated stream only when requested, just as for chat attachments. */
@Composable
fun MusicPlayback(
    mediaId: String,
    url: String?,
) {
    var opened by remember(mediaId) { mutableStateOf(false) }
    if (!opened) {
        TextButton(onClick = { opened = true }) {
            Icon(Icons.Filled.PlayArrow, null)
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.gaia_ui_play_audio))
        }
        return
    }
    key(mediaId) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.weight(1f).heightIn(min = 48.dp), verticalArrangement = Arrangement.Center) {
                InlineAudioPlayer(mediaId, null, { url }) { MusicControls(it) }
            }
            IconButton(onClick = { opened = false }) {
                Icon(Icons.Outlined.Close, stringResource(R.string.gaia_ui_close_audio))
            }
        }
    }
}

private data class Playback(
    val playing: Boolean,
    val duration: Long,
    val position: Long,
    val seekable: Boolean,
    val loading: Boolean,
)

private fun Player.snapshot() =
    Playback(
        playing = isPlaying,
        duration = duration.coerceAtLeast(0),
        position = currentPosition,
        seekable = isCurrentMediaItemSeekable,
        loading = playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE,
    )

@Composable
private fun MusicControls(player: Player) {
    var state by remember(player) { mutableStateOf(player.snapshot()) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onEvents(
                    player: Player,
                    events: Player.Events,
                ) {
                    state = player.snapshot()
                }
            }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    if (state.loading) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledIconButton(onClick = {
            if (state.playing) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                player.play()
            }
        }) {
            if (state.playing) {
                Icon(Icons.Filled.Pause, stringResource(R.string.gaia_ui_pause_audio))
            } else {
                Icon(Icons.Filled.PlayArrow, stringResource(R.string.gaia_ui_play_audio))
            }
        }
        PlaybackPosition(player, state)
    }
}

@Composable
private fun PlaybackPosition(
    player: Player,
    state: Playback,
) {
    var position by remember(state) { mutableLongStateOf(state.position) }
    var seek by remember(player) { mutableStateOf<Long?>(null) }
    LaunchedEffect(state) {
        withContext(Dispatchers.Main.immediate) {
            while (player.isPlaying) {
                position = player.currentPosition
                delay(250)
            }
        }
    }
    val elapsed = DateUtils.formatElapsedTime((seek ?: position) / 1000)
    val total = DateUtils.formatElapsedTime(state.duration / 1000)
    val time = if (state.duration > 0) stringResource(R.string.gaia_ui_audio_time, elapsed, total) else elapsed
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (state.duration > 0) {
            val label = stringResource(R.string.gaia_ui_audio_position)
            Slider(
                value = (seek ?: position).toFloat(),
                valueRange = 0f..state.duration.toFloat(),
                enabled = state.seekable,
                onValueChange = { seek = it.toLong() },
                onValueChangeFinished = {
                    seek?.let(player::seekTo)
                    seek = null
                },
                modifier =
                    Modifier.semantics {
                        contentDescription = label
                        stateDescription = time
                    },
            )
        }
        Text(time, style = MaterialTheme.typography.labelMedium)
    }
}
