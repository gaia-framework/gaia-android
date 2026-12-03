package com.gaiaframework.gaia.core.ui.voice

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.domain.voice.VoiceEntryPlaybackState
import com.gaiaframework.gaia.core.ui.AudioPreviewPlayer
import com.gaiaframework.gaia.core.ui.R

@Composable
fun VoiceEntryPlayback(
    state: VoiceEntryPlaybackState,
    enabled: Boolean,
    stop: () -> Unit,
    ended: (Long) -> Unit,
) {
    val completed by rememberUpdatedState { ended(state.revision) }
    val player = remember { AudioPreviewPlayer(onCompleted = { completed() }) }
    DisposableEffect(player) {
        onDispose {
            player.dispose()
            stop()
        }
    }
    LaunchedEffect(state.revision, state.url, enabled) {
        player.dispose()
        if (enabled) state.url?.let { player.toggle(it) }
    }

    if (state.loading) Text(stringResource(R.string.gaia_ui_preparing_message_audio))
    state.notice?.let { Text(it) }
    if (state.loading || state.url != null) TextButton(onClick = stop) { Text(stringResource(R.string.gaia_ui_stop_playback)) }
    player.error?.let { Text(it) }
}
