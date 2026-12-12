package com.gaiaframework.gaia.core.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.ui.PlayerView
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import kotlinx.coroutines.CancellationException

val LocalVideoMediaRepository = staticCompositionLocalOf<MediaRepository?> { null }

@Composable
fun ChatVideoAttachment(
    mediaId: String?,
    url: String?,
    onOpen: () -> Unit = {},
) {
    var open by rememberSaveable(mediaId, url) { mutableStateOf(false) }
    TextButton(
        onClick = {
            onOpen()
            open = true
        },
        enabled = mediaId != null || url != null,
        colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
    ) {
        Icon(Icons.Filled.PlayArrow, contentDescription = null)
        Text(stringResource(R.string.gaia_ui_play_video))
    }
    if (open) {
        Dialog(onDismissRequest = { open = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { open = false }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.gaia_ui_close_video),
                            tint = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        stringResource(R.string.gaia_ui_video_title),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    var attempt by remember { mutableIntStateOf(0) }
                    key(attempt) { VideoPlayer(mediaId, url) { attempt++ } }
                }
            }
        }
    }
}

@Composable
fun GeneratedVideoCard(mediaId: String) {
    var playing by remember(mediaId) { mutableStateOf(false) }
    var attempt by remember(mediaId) { mutableIntStateOf(0) }
    Column {
        Text("Generated video", style = MaterialTheme.typography.titleSmall)
        if (playing) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black), contentAlignment = Alignment.Center) {
                key(mediaId, attempt) { VideoPlayer(mediaId, null) { attempt++ } }
            }
        } else {
            TextButton(onClick = { playing = true }) { Text("Play inline") }
        }
        ChatVideoAttachment(mediaId, null) { playing = false }
        LocalOpenSavedMedia.current?.let { open -> TextButton(onClick = { open(mediaId) }) { Text("Video details") } }
    }
}

@Composable
private fun VideoPlayer(
    mediaId: String?,
    url: String?,
    retry: () -> Unit,
) {
    val repository = LocalVideoMediaRepository.current
    var source by remember { mutableStateOf<Uri?>(null) }
    var failed by remember { mutableStateOf(false) }
    var softwareDecoder by remember { mutableStateOf(false) }
    var startPosition by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    LaunchedEffect(mediaId, url, repository) {
        try {
            source = resolveChatMediaUri(repository, mediaId, url, "video")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") error: Exception,
        ) {
            failed = true
        }
    }
    val uri = source
    if (failed) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.gaia_ui_video_unavailable), color = Color.White)
            TextButton(onClick = retry) { Text(stringResource(R.string.gaia_ui_retry_video), color = Color.White) }
        }
    } else if (uri == null) {
        CircularProgressIndicator()
    } else {
        key(softwareDecoder) {
            VideoSurface(uri, startPosition, softwareDecoder) { error, position ->
                if (!softwareDecoder && error.errorCode in decoderFailures) {
                    startPosition = position
                    softwareDecoder = true
                } else {
                    failed = true
                }
            }
        }
    }
}

// A delivery URL can be signed. Present a generic error to the viewer and keep the URL out of logs.
internal suspend fun resolveChatMediaUri(
    repository: MediaRepository?,
    mediaId: String?,
    fallback: String?,
    kind: String,
): Uri {
    if (mediaId != null && repository != null) {
        // The repository enforces the installation delivery policy, including development loopback.
        return Uri.parse(requireNotNull(repository.media(mediaId).previewUrl))
    }
    val value = fallback
    require(!value.isNullOrEmpty())
    val uri = Uri.parse(value)
    require(
        (uri.scheme.equals("https", ignoreCase = true) && uri.host != null && uri.userInfo == null) ||
            acceptedInlineMedia(value, kind),
    )
    return uri
}

private val decoderFailures = setOf(PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODING_FAILED)

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoSurface(
    uri: Uri,
    startPosition: Long,
    softwareDecoder: Boolean,
    onFailure: (PlaybackException, Long) -> Unit,
) {
    val context = LocalContext.current
    val player =
        remember {
            val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
            if (softwareDecoder) renderers.setMediaCodecSelector(MediaCodecSelector.PREFER_SOFTWARE)
            ExoPlayer.Builder(context, renderers).build().apply {
                setAudioAttributes(androidx.media3.common.AudioAttributes.DEFAULT, true)
                setHandleAudioBecomingNoisy(true)
            }
        }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    onFailure(error, player.currentPosition.coerceAtLeast(0L))
                }
            }
        player.addListener(listener)
        player.setMediaItem(
            MediaItem
                .Builder()
                .setUri(uri)
                .setMimeType(MimeTypes.VIDEO_MP4)
                .build(),
            startPosition,
        )
        player.prepare()
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    var resumePlayback by remember { mutableStateOf(true) }
    LifecycleResumeEffect(player) {
        if (resumePlayback) player.play()
        onPauseOrDispose {
            resumePlayback = player.playWhenReady
            player.pause()
        }
    }
    AndroidView(
        factory = {
            PlayerView(it).apply {
                this.player = player
                setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            }
        },
        modifier = Modifier.fillMaxSize(),
        onRelease = { it.player = null },
    )
}
