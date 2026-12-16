package com.gaiaframework.gaia.core.ui

import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ChatAudioAttachment(
    mediaId: String?,
    url: String?,
) {
    androidx.compose.runtime.key(mediaId, url) { ChatAudioPlayback(mediaId) { url } }
}

@Composable
fun ChatAudioPlayback(
    mediaId: String?,
    pickedUri: Uri? = null,
    displayName: String? = null,
    source: () -> String?,
) {
    var opened by remember { mutableStateOf(false) }
    Column {
        TextButton(
            onClick = { opened = !opened },
            modifier = Modifier.semantics { displayName?.let { stateDescription = it } },
        ) {
            if (!opened) {
                Icon(Icons.Filled.PlayArrow, null)
                Spacer(Modifier.width(4.dp))
            }
            Text(stringResource(if (opened) R.string.gaia_ui_close_audio else R.string.gaia_ui_play_audio))
        }
        if (opened) InlineAudioPlayer(mediaId, pickedUri, source)
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun InlineAudioPlayer(
    mediaId: String?,
    pickedUri: Uri?,
    source: () -> String?,
    controls: @Composable (Player) -> Unit = { DefaultAudioControls(it) },
) {
    val repository = LocalVideoMediaRepository.current
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val player =
        remember {
            ExoPlayer.Builder(context).build().apply {
                setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
                setHandleAudioBecomingNoisy(true)
            }
        }
    var failed by remember { mutableStateOf(false) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    failed = true
                }
            }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LifecycleResumeEffect(player) { onPauseOrDispose { player.pause() } }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(mediaId, pickedUri, repository, attempt) {
        try {
            val fallback = withContext(Dispatchers.Default) { source() }
            val uri = pickedUri?.takeIf { it.scheme == "content" } ?: resolveChatMediaUri(repository, mediaId, fallback, "audio")
            // URI lookup can resume off the main looper. Media3 requires its application thread.
            withContext(Dispatchers.Main.immediate) {
                player.setMediaItem(MediaItem.fromUri(uri))
                player.prepare()
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) player.play()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    if (failed) {
        Text(
            stringResource(R.string.gaia_ui_audio_error),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
        )
        TextButton(onClick = {
            failed = false
            attempt++
        }) { Text(stringResource(R.string.gaia_ui_retry_audio)) }
    } else {
        controls(player)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun DefaultAudioControls(player: Player) {
    AndroidView(
        factory = {
            PlayerView(it).apply {
                this.player = player
                artworkDisplayMode = PlayerView.ARTWORK_DISPLAY_MODE_OFF
                controllerShowTimeoutMs = 0
                controllerHideOnTouch = false
                showController()
            }
        },
        modifier = Modifier.widthIn(min = 220.dp, max = 320.dp).fillMaxWidth().height(96.dp),
        onRelease = { it.player = null },
    )
}
