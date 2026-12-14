package com.gaiaframework.gaia.core.realtime.live

import android.content.Context
import android.media.AudioManager
import dagger.hilt.android.qualifiers.ApplicationContext
import io.livekit.android.AudioOptions
import io.livekit.android.ConnectOptions
import io.livekit.android.LiveKit
import io.livekit.android.LiveKitOverrides
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.track.LocalAudioTrack
import io.livekit.android.room.track.RemoteAudioTrack
import io.livekit.android.room.track.RemoteTrackPublication
import io.livekit.android.room.track.Track
import io.livekit.android.util.LoggingLevel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import javax.inject.Inject

class LiveKitVoiceAudioFactory(
    private val context: Context,
    private val createRoom: (Context, AudioOptions) -> Room,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        context,
        { current, audio -> LiveKit.create(current, overrides = LiveKitOverrides(audioOptions = audio)) },
    )

    private val microphoneOwnership = Mutex()

    fun create(
        scope: CoroutineScope,
        changed: (Boolean) -> Unit,
        failed: () -> Unit,
    ): LiveKitVoiceAudio =
        LiveKitVoiceAudio(context, scope, microphoneOwnership, changed, failed) { current ->
            val advertisedRate = current.getSystemService(AudioManager::class.java)?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
            val deviceRate = nativeVoiceDeviceRate(advertisedRate)
            val audio =
                AudioOptions(javaAudioDeviceModuleCustomizer = { builder ->
                    // Use one native rate so echo processing does not narrow received audio.
                    deviceRate?.let { builder.setSampleRate(it) }
                })
            createRoom(current, audio)
        }
}

/** RTC owns capture and output. The authenticated GAIA socket owns call control. */
class LiveKitVoiceAudio internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val microphoneOwnership: Mutex,
    private val changed: (Boolean) -> Unit,
    private val failed: () -> Unit,
    private val createRoom: (Context) -> Room,
) {
    @Volatile private var stopped = false

    @Volatile private var microphone: LocalAudioTrack? = null

    @Volatile private var assistant: RemoteAudioTrack? = null

    @Volatile private var active = false

    @Volatile private var outputMuted = true
    private var room: Room? = null
    private var events: Job? = null
    private val subscribed = CompletableDeferred<Unit>()
    private val playbackHealth = VoiceRtcPlaybackHealth()

    @Volatile private var playoutMeter = RtcPlayoutMeter()

    @Volatile private var receiverReady: Boolean? = null

    @Volatile private var reconnecting = false
    private var mediaGeneration = 0
    private var roomName = ""
    private var ownsMicrophone = false
    private var assistantIdentity = ""
    private var assistantName = ""

    suspend fun connect(payload: JsonObject) =
        withContext(Dispatchers.Main.immediate) {
            check(!stopped && room == null)

            val grant = payload.getValue("grant").jsonObject

            fun field(name: String) = grant.getValue(name).jsonPrimitive.content
            mediaGeneration = field("mediaGeneration").toInt()
            roomName = field("room")
            assistantIdentity = field("assistantIdentity")
            assistantName = field("assistantTrack")
            withTimeout(25_000) { microphoneOwnership.lock(this@LiveKitVoiceAudio) }
            ownsMicrophone = true

            if (stopped) {
                releaseOwnership()
                error("Call ended before microphone preparation")
            }
            LiveKit.loggingLevel = LoggingLevel.OFF

            val current =
                runCatching { createRoom(context) }
                    .onFailure { releaseOwnership() }
                    .getOrThrow()
            room = current
            events =
                scope.launch(Dispatchers.Main.immediate) {
                    current.events.collect { event ->
                        if (stopped || room !== current) return@collect
                        handle(event)
                    }
                }
            var connected = false

            try {
                withTimeout(25_000) {
                    current.connect(field("url"), field("token"), ConnectOptions(autoSubscribe = false))
                    check(!stopped && current.name == roomName)
                    check(current.localParticipant.identity?.value == field("identity"))
                    subscribeExisting(current)
                    publishMicrophone(current, field("microphoneTrack"))
                    subscribed.await()
                    awaitVoiceRtcReceiver(present = { playback() != null }, stopped = { stopped })
                    connected = true
                }
            } finally {
                if (!connected) stop()
            }
        }

    private fun subscribeExisting(current: Room) {
        current.remoteParticipants.values.forEach { participant ->
            participant.trackPublications.values.forEach { publication ->
                if (matchesAssistant(participant.identity?.value, publication.name, publication.kind)) {
                    (publication as? RemoteTrackPublication)?.setSubscribed(true)
                }
            }
        }
    }

    private suspend fun publishMicrophone(
        current: Room,
        name: String,
    ) {
        val local = current.localParticipant.createAudioTrack(name = name)
        local.enabled = false

        if (stopped) {
            local.stop()
            local.dispose()
            error("Call ended during microphone preparation")
        }
        microphone = local

        check(current.localParticipant.publishAudioTrack(local))
        check(!stopped)
    }

    private fun matchesAssistant(
        identity: String?,
        name: String,
        kind: Track.Kind,
    ): Boolean = identity == assistantIdentity && name == assistantName && kind == Track.Kind.AUDIO

    private val tracksReady: Boolean get() = assistant != null && microphone != null
    private val playing: Boolean get() = active && !outputMuted

    private fun handle(event: RoomEvent) {
        if (lostVoiceAssistant(event, assistant?.sid, assistantIdentity)) {
            lost()
            return
        }

        when (event) {
            is RoomEvent.TrackPublished -> subscribePublished(event)
            is RoomEvent.TrackSubscribed -> acceptTrack(event)
            is RoomEvent.Reconnecting -> {
                reconnecting = true
                controls(false, true, true)
                changed(false)
            }
            is RoomEvent.Reconnected -> {
                reconnecting = false
                changed(tracksReady && receiverReady == true)
            }
            is RoomEvent.Disconnected -> lost()
            else -> Unit
        }
    }

    private fun subscribePublished(event: RoomEvent.TrackPublished) {
        if (matchesAssistant(event.participant.identity?.value, event.publication.name, event.publication.kind)) {
            (event.publication as? RemoteTrackPublication)?.setSubscribed(true)
        }
    }

    private fun acceptTrack(event: RoomEvent.TrackSubscribed) {
        val track = event.track as? RemoteAudioTrack

        if (!matchesAssistant(event.participant.identity?.value, event.publication.name, event.publication.kind) || track == null) {
            (event.publication as? RemoteTrackPublication)?.setSubscribed(false)
            return
        }
        track.setVolume(0.0)
        playoutMeter = RtcPlayoutMeter()
        assistant = track
        subscribed.complete(Unit)
    }

    fun controls(
        enabled: Boolean,
        microphoneMuted: Boolean,
        speakerMuted: Boolean,
    ) {
        val wasAudible = playing
        active = enabled && !stopped
        outputMuted = speakerMuted
        if (wasAudible != playing) playoutMeter = RtcPlayoutMeter()
        microphone?.enabled = active && !microphoneMuted
        assistant?.setVolume(if (active && !speakerMuted) 1.0 else 0.0)
    }

    internal suspend fun playback(): RoomPlayback? {
        val tracks = currentTracks() ?: return null
        val (remote, local) = tracks
        val meter = playoutMeter
        val inbound =
            remote
                .getRTCStats()
                ?.statsMap
                ?.values
                ?.firstOrNull { it.type == "inbound-rtp" }
                ?.members
                .orEmpty()
        val outbound =
            local
                .getRTCStats()
                ?.statsMap
                ?.values
                ?.firstOrNull { it.type == "outbound-rtp" }
                ?.members
                .orEmpty()
        if (stopped || remote !== assistant || local !== microphone) return null
        return trackIds(remote, local)?.let { ids ->
            if (!observeReceiver(inbound.isNotEmpty())) return null
            // Readiness, mute and track changes may have invalidated this in-flight sample.
            val audible = playing && remote.enabled
            val level = meter.sample(inbound, audible && meter === playoutMeter)
            RoomPlayback(playbackReport(ids, inbound, outbound, remote.enabled), level)
        }
    }

    private fun observeReceiver(present: Boolean): Boolean {
        val health = playbackHealth.observe(present, System.nanoTime() / 1_000_000)

        if (health == VoiceRtcPlaybackHealth.State.LOST) {
            lost()
            return false
        }

        val ready = health == VoiceRtcPlaybackHealth.State.READY

        if (receiverReady != ready) {
            receiverReady = ready
            if (!ready) controls(false, true, true)
            changed(ready && !reconnecting && tracksReady)
        }

        return ready
    }

    private fun currentTracks(): Pair<RemoteAudioTrack, LocalAudioTrack>? {
        val remote = assistant ?: return null
        val local = microphone ?: return null

        return if (stopped) null else remote to local
    }

    private fun trackIds(
        remote: RemoteAudioTrack,
        local: LocalAudioTrack,
    ): Pair<String, String>? {
        val remoteId = remote.sid ?: return null
        val localId = local.sid ?: return null

        return remoteId to localId
    }

    private fun playbackReport(
        ids: Pair<String, String>,
        inbound: Map<String, Any>,
        outbound: Map<String, Any>,
        remoteEnabled: Boolean,
    ): JsonObject =
        buildJsonObject {
            put("mediaGeneration", mediaGeneration)
            put("room", roomName)
            put("assistantTrackId", ids.first)
            put("microphoneTrackId", ids.second)
            put("provenance", "rtc_track_statistics")
            put("playbackSeconds", (inbound["totalSamplesDuration"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0)
            put("playing", playing && remoteEnabled)
            (inbound["bytesReceived"] as? Number)?.let { put("receivedBytes", it.toLong()) }
            (outbound["bytesSent"] as? Number)?.let { put("sentBytes", it.toLong()) }
            (inbound["packetsReceived"] as? Number)?.let { put("packetsReceived", it.toLong()) }
            (inbound["concealedSamples"] as? Number)?.let { put("concealedSamples", it.toLong()) }
            (inbound["jitter"] as? Number)?.let { put("jitter", it.toDouble()) }
        }

    private fun lost() {
        if (stopped) return
        stop()
        failed()
    }

    fun stop() {
        if (stopped) return
        stopped = true
        active = false
        microphone?.enabled = false
        assistant?.setVolume(0.0)
        subscribed.cancel()
        events?.cancel()

        val previous = room
        room = null
        microphone = null
        assistant = null
        // Teardown must outlive cancellation of the call's coroutine scope.
        CoroutineScope(Dispatchers.Main.immediate).launch {
            withContext(NonCancellable) {
                try {
                    previous?.release()
                } finally {
                    releaseOwnership()
                }
            }
        }
    }

    private fun releaseOwnership() {
        if (ownsMicrophone) {
            ownsMicrophone = false
            microphoneOwnership.unlock(this)
        }
    }
}

private fun lostVoiceAssistant(
    event: RoomEvent,
    sid: String?,
    identity: String,
): Boolean {
    val lostSid =
        when (event) {
            is RoomEvent.TrackUnsubscribed -> event.track.sid
            is RoomEvent.TrackUnpublished -> event.publication.sid
            is RoomEvent.TrackSubscriptionPermissionChanged -> event.trackPublication.sid.takeUnless { event.subscriptionAllowed }
            is RoomEvent.ParticipantDisconnected -> return event.participant.identity?.value == identity
            else -> null
        }
    return sid != null && sid == lostSid
}
