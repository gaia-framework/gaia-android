package com.gaiaframework.gaia

import org.json.JSONArray
import org.json.JSONObject

internal data class NativeVoiceCaptureOptionFlags(
    val echoCancellation: Boolean,
    val noiseSuppression: Boolean,
    val autoGainControl: Boolean,
    val highPassFilter: Boolean,
    val typingNoiseDetection: Boolean,
)

internal data class NativeVoiceModelInputFlags(
    val active: Boolean,
    val muted: Boolean,
    val outputMuted: Boolean,
)

internal data class NativeVoiceTrackInputFlags(
    val enabled: Boolean?,
    val roomState: String,
    val readStartedAtMs: Long,
    val readCompletedAtMs: Long,
)

/** Primitive snapshots only; SDK getters/stats execute on IO coroutines, never the audio callback. */
internal class NativeVoiceSyntheticInputState {
    @Volatile var publishedCaptureOptions: NativeVoiceCaptureOptionFlags? = null

    @Volatile var latestTrack = NativeVoiceTrackInputFlags(null, "UNKNOWN", 0, 0)
    private val frames = arrayOfNulls<Frame>(2_000)
    private var count = 0
    private var observedBytes = 0
    private var overflow = false
    private val rtp = mutableListOf<JSONObject>()
    private var rtpOverflow = false

    private data class Frame(
        val at: Long,
        val track: NativeVoiceTrackInputFlags,
        val model: NativeVoiceModelInputFlags?,
        val byteOffset: Int,
        val bytes: Int,
    )

    @Synchronized
    fun record(
        at: Long,
        model: NativeVoiceModelInputFlags?,
        bytes: Int,
    ) {
        require(bytes > 0)

        if (count < frames.size) frames[count++] = Frame(at, latestTrack, model, observedBytes, bytes) else overflow = true
        observedBytes += bytes
    }

    @Synchronized
    fun recordRtp(
        at: Long,
        rows: List<JSONObject>,
    ) {
        if (rtp.size < 160) rtp.add(JSONObject().put("atElapsedMs", at).put("rows", JSONArray(rows))) else rtpOverflow = true
    }

    @Synchronized
    fun snapshot(bypass: Boolean): JSONObject {
        val rows = JSONArray()

        for (index in 0 until count) {
            val frame = checkNotNull(frames[index])
            rows.put(
                JSONObject()
                    .put("callbackAtElapsedMs", frame.at)
                    .put("preencoderByteOffset", frame.byteOffset)
                    .put("preencoderBytes", frame.bytes)
                    .put("trackEnabled", frame.track.enabled ?: JSONObject.NULL)
                    .put("roomState", frame.track.roomState)
                    .put("trackReadStartedAtElapsedMs", frame.track.readStartedAtMs)
                    .put("trackReadCompletedAtElapsedMs", frame.track.readCompletedAtMs)
                    .put("modelActive", frame.model?.active ?: JSONObject.NULL)
                    .put("modelMuted", frame.model?.muted ?: JSONObject.NULL)
                    .put("modelOutputMuted", frame.model?.outputMuted ?: JSONObject.NULL),
            )
        }

        val options = publishedCaptureOptions
        val configured =
            options?.let {
                JSONObject()
                    .put("echoCancellation", it.echoCancellation)
                    .put("noiseSuppression", it.noiseSuppression)
                    .put(
                        "autoGainControl",
                        it.autoGainControl,
                    ).put("highPassFilter", it.highPassFilter)
                    .put("typingNoiseDetection", it.typingNoiseDetection)
            }

        return JSONObject()
            .put("frames", rows)
            .put("overflow", overflow)
            .put("rtp", JSONArray(rtp.map { JSONObject(it.toString()) }))
            .put("rtpOverflow", rtpOverflow)
            .put("syntheticDspBypass", bypass)
            .put("publishedCaptureOptions", configured ?: JSONObject.NULL)
            .put("hardwareAecRequested", if (bypass) false else JSONObject.NULL)
            .put("hardwareNoiseSuppressorRequested", if (bypass) false else JSONObject.NULL)
            .put("rawTapStage", "before_native_capture_processing_and_encoder")
            .put("encoderInputNotDirectlyObserved", true)
            .put("trackSamplingIntervalMs", 20)
            .put("rtpSamplingIntervalMs", 1_000)
            .put(
                "boundary",
                "Public SDK enabled sampled off callback; each generated frame retains sample age. Model flags are current StateFlow snapshots. No credentials/IP/audio in state rows.",
            )
    }
}

/** Only numeric sender-path counters are retained, never candidate addresses or identifiers. */
internal fun syntheticMicrophoneRtpEvidence(
    type: String,
    members: Map<String, Any>,
): JSONObject? {
    if (type !in setOf("outbound-rtp", "remote-inbound-rtp", "candidate-pair", "media-source")) return null

    val result = JSONObject().put("type", type)

    if (members["kind"] == "audio" || members["mediaType"] == "audio") result.put("kind", "audio")
    for (field in listOf(
        "packetsSent",
        "bytesSent",
        "packetsLost",
        "fractionLost",
        "nackCount",
        "jitter",
        "roundTripTime",
        "currentRoundTripTime",
        "audioLevel",
        "totalAudioEnergy",
        "totalSamplesDuration",
    )) {
        val value = members[field] as? Number ?: continue

        if (value.toDouble().isFinite()) result.put(field, value)
    }

    return result
}
