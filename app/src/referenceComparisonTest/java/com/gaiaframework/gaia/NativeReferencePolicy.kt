package com.gaiaframework.gaia

import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** Test-only fixed source and owned Cloud admission; never installed into app DI. */
internal object NativeReferencePolicy {
    const val SOURCE_SHA = "0171a50f269f302b000fab71c20548e9d2e24a11cdf379eff00646cdaa76673a"
    const val CLOUD_HOST = "gaia-framework-y3taqs3p.livekit.cloud"
    const val DECODED_SHA = "95ef8f53f00ea3ebbb6c7e16697e2231d548bcb2d4598a69d56bef89bb98f0cd"

    fun pairedHash(phase: String): String =
        when (phase) {
            "original" -> SOURCE_SHA
            "decoded" -> DECODED_SHA
            else -> error("Unknown local comparison phase")
        }

    fun requirePairedSource(
        wave: ByteArray,
        phase: String,
    ): ByteArray {
        val expectedHash = pairedHash(phase)

        require(wave.size == 288_044) { "Expected exact six-second paired PCM" }

        val hash = MessageDigest.getInstance("SHA-256").digest(wave).joinToString("") { "%02x".format(it) }

        require(hash == expectedHash) { "Paired waveform identity differs" }

        val header = ByteBuffer.wrap(wave).order(ByteOrder.LITTLE_ENDIAN)

        require(String(wave, 0, 4) == "RIFF" && String(wave, 8, 4) == "WAVE" && String(wave, 36, 4) == "data")
        require(header.getInt(16) == 16 && header.getShort(20).toInt() == 1)
        require(header.getInt(24) == 24_000 && header.getShort(22).toInt() == 1 && header.getShort(34).toInt() == 16)
        require(header.getInt(40) == 288_000)

        return wave.copyOfRange(44, wave.size)
    }

    fun requireSource(wave: ByteArray): ByteArray {
        require(wave.size == 288_044) { "Expected exact six-second reference" }

        val hash = MessageDigest.getInstance("SHA-256").digest(wave).joinToString("") { "%02x".format(it) }

        require(hash == SOURCE_SHA) { "Reference identity differs" }

        val header = ByteBuffer.wrap(wave).order(ByteOrder.LITTLE_ENDIAN)

        require(header.getInt(24) == 24_000 && header.getShort(22).toInt() == 1 && header.getShort(34).toInt() == 16)

        return wave.copyOfRange(44, wave.size)
    }

    fun requireBridge(value: String): String {
        val uri = URI(value)

        require(uri.scheme == "http" && uri.host == "127.0.0.1" && uri.port in 1024..65535)
        require(uri.rawUserInfo == null && uri.rawQuery == null && uri.rawFragment == null && uri.path.isNullOrEmpty())

        return value
    }

    fun requireGrant(
        url: String,
        room: String,
        identity: String,
        assistant: String,
        generation: Int,
        tracks: Pair<String, String>,
    ) {
        val uri = URI(url)

        require(uri.scheme == "wss" && uri.host == CLOUD_HOST && uri.rawUserInfo == null && uri.rawQuery == null)
        require(room.startsWith("gaia-voice-") && identity.startsWith("caller-") && assistant.startsWith("gaia-"))
        require(identity != assistant && generation == 1 && tracks == ("gaia-assistant" to "gaia-microphone"))
    }

    fun requireMuted(enabled: Boolean) {
        check(!enabled) { "Reference microphone unexpectedly enabled" }
    }
}
