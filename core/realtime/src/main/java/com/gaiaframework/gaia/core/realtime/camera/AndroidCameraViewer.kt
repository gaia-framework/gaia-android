package com.gaiaframework.gaia.core.realtime.camera

import android.content.Context
import android.view.View
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.CameraViewerGrant
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import io.livekit.android.AudioOptions
import io.livekit.android.AudioType
import io.livekit.android.ConnectOptions
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.audio.NoAudioHandler
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.renderer.SurfaceViewRenderer
import io.livekit.android.room.track.RemoteAudioTrack
import io.livekit.android.room.track.RemoteTrackPublication
import io.livekit.android.room.track.RemoteVideoTrack
import io.livekit.android.room.track.Track
import io.livekit.android.util.LoggingLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import livekit.org.webrtc.VideoSink
import java.util.concurrent.atomic.AtomicBoolean

/** A subscriber only. This viewer never creates or publishes microphone/camera tracks. */
class AndroidCameraViewer internal constructor(
    context: Context,
    private val scope: CoroutineScope,
    private val callbacks: CameraViewerCallbacks,
    private val development: Boolean,
    private val voice: VoiceSessions,
) {
    private val renderer = SurfaceViewRenderer(context)
    private val room =
        LiveKit.create(
            context,
            overrides =
                LiveKitOverrides(
                    audioOptions =
                        AudioOptions(
                            audioOutputType = AudioType.MediaAudioType(),
                            audioHandler = NoAudioHandler(),
                            disableAudioPrewarming = true,
                            disableCommunicationModeWorkaround = true,
                        ),
                ),
        )
    private var video: RemoteVideoTrack? = null
    private var frameSink: VideoSink? = null
    private var events: Job? = null
    private var voiceObserver: Job? = null
    private var closed = false
    private var muted = true
    val view: View get() = renderer

    init {
        room.initVideoRenderer(renderer)
    }

    suspend fun connect(grant: CameraViewerGrant) {
        check(validCameraViewerGrant(grant, development)) { "The viewer authorization is invalid or expired." }
        LiveKit.loggingLevel = LoggingLevel.OFF
        events = scope.launch { room.events.collect { handle(it) } }
        voiceObserver = scope.launch { voice.state.collect { if (it.connection in ACTIVE_VOICE) setMuted(true) } }
        withTimeout(25_000) { room.connect(grant.websocketUrl, grant.token, ConnectOptions(autoSubscribe = false)) }
        check(!closed)
        subscribe()
    }

    fun setMuted(value: Boolean): Boolean {
        if (!value && voice.state.value.connection in ACTIVE_VOICE) return false
        muted = value
        callbacks.muted(value)
        room.remoteParticipants.values.forEach { participant ->
            participant.trackPublications.values.forEach { publication ->
                (publication.track as? RemoteAudioTrack)?.setVolume(if (muted) 0.0 else 1.0)
                if (publication.kind == Track.Kind.AUDIO) (publication as? RemoteTrackPublication)?.setSubscribed(!muted)
            }
        }
        return true
    }

    private fun subscribe() {
        room.remoteParticipants.values.forEach { participant ->
            participant.trackPublications.values.forEach { publication ->
                val wanted = publication.kind == Track.Kind.VIDEO || (publication.kind == Track.Kind.AUDIO && !muted)
                (publication as? RemoteTrackPublication)?.setSubscribed(wanted)
            }
        }
    }

    private fun handle(event: RoomEvent) {
        if (closed) return
        when (event) {
            is RoomEvent.TrackPublished -> subscribe()
            is RoomEvent.TrackSubscribed -> accept(event.track)
            is RoomEvent.TrackUnsubscribed -> lostVideo(event.track)
            is RoomEvent.Reconnecting -> awaitNextFrame()
            is RoomEvent.Reconnected -> {
                subscribe()
            }
            is RoomEvent.Disconnected -> {
                callbacks.failed()
                close()
            }
            else -> Unit
        }
    }

    private fun awaitNextFrame() {
        callbacks.ready(false)
        video?.let { current ->
            frameSink?.let(current::removeRenderer)
            observeFirstFrame(current)
        }
    }

    private fun lostVideo(track: Track) {
        if (track === video) {
            detach()
            callbacks.ready(false)
        }
    }

    private fun accept(track: Track) {
        when (track) {
            is RemoteVideoTrack -> {
                detach()
                video = track
                track.addRenderer(renderer)
                observeFirstFrame(track)
            }
            is RemoteAudioTrack -> track.setVolume(if (muted) 0.0 else 1.0)
        }
    }

    private fun observeFirstFrame(track: RemoteVideoTrack) {
        val received = AtomicBoolean(false)
        val sink =
            VideoSink {
                if (received.compareAndSet(false, true)) {
                    scope.launch(Dispatchers.Main.immediate) {
                        if (!closed && video === track) callbacks.ready(true)
                    }
                }
            }
        frameSink = sink
        track.addRenderer(sink)
    }

    private fun detach() {
        video?.removeRenderer(renderer)
        frameSink?.let { video?.removeRenderer(it) }
        frameSink = null
        video = null
    }

    fun close() {
        if (closed) return
        closed = true
        setMuted(true)
        events?.cancel()
        voiceObserver?.cancel()
        detach()
        // Release must outlive cancellation of the composition's scope.
        CoroutineScope(Dispatchers.Main.immediate).launch {
            withContext(NonCancellable) {
                try {
                    room.release()
                } finally {
                    renderer.release()
                }
            }
        }
    }

    private companion object {
        val ACTIVE_VOICE = setOf(VoiceConnectionState.CONNECTING, VoiceConnectionState.ACTIVE, VoiceConnectionState.INTERRUPTED)
    }
}
