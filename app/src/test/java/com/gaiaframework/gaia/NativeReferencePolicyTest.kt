package com.gaiaframework.gaia

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NativeReferencePolicyTest {
    @Test fun onlyDeviceReversedLoopbackIsPermitted() {
        assertEquals("http://127.0.0.1:27890", NativeReferencePolicy.requireBridge("http://127.0.0.1:27890"))
        listOf("http://192.168.1.3:27890", "https://127.0.0.1:27890", "http://127.0.0.1:27890?token=hidden").forEach {
            assertThrows(IllegalArgumentException::class.java) { NativeReferencePolicy.requireBridge(it) }
        }
    }

    @Test fun sourceSubstitutionCannotReachPlayback() {
        assertThrows(IllegalArgumentException::class.java) { NativeReferencePolicy.requireSource(ByteArray(288_044)) }
        assertThrows(IllegalArgumentException::class.java) { NativeReferencePolicy.requireSource(ByteArray(144_044)) }
    }

    @Test fun wrongDestinationAndGenerationFailClosed() {
        fun verify(
            url: String,
            generation: Int,
        ) = NativeReferencePolicy.requireGrant(
            url,
            "gaia-voice-owned",
            "caller-owned",
            "gaia-owned",
            generation,
            "gaia-assistant" to "gaia-microphone",
        )
        verify("wss://${NativeReferencePolicy.CLOUD_HOST}/", 1)
        assertThrows(IllegalArgumentException::class.java) { verify("ws://${NativeReferencePolicy.CLOUD_HOST}/", 1) }
        assertThrows(IllegalArgumentException::class.java) { verify("wss://other.livekit.cloud/", 1) }
        assertThrows(IllegalArgumentException::class.java) { verify("wss://${NativeReferencePolicy.CLOUD_HOST}/", 2) }
    }

    @Test fun unexpectedUnmuteFailsClosed() {
        NativeReferencePolicy.requireMuted(false)
        assertThrows(IllegalStateException::class.java) { NativeReferencePolicy.requireMuted(true) }
    }

    @Test fun decodedAndOriginalPhasesHaveDistinctExactIdentities() {
        assertEquals("0171a50f269f302b000fab71c20548e9d2e24a11cdf379eff00646cdaa76673a", NativeReferencePolicy.pairedHash("original"))
        assertEquals("95ef8f53f00ea3ebbb6c7e16697e2231d548bcb2d4598a69d56bef89bb98f0cd", NativeReferencePolicy.pairedHash("decoded"))
        assertThrows(IllegalStateException::class.java) { NativeReferencePolicy.pairedHash("cloud") }
    }

    @Test fun unknownPhaseOrSubstitutedWaveformCannotReachLocalPlayer() {
        assertThrows(IllegalStateException::class.java) { NativeReferencePolicy.requirePairedSource(ByteArray(288_044), "media") }

        for (phase in listOf("original", "decoded")) {
            assertThrows(IllegalArgumentException::class.java) { NativeReferencePolicy.requirePairedSource(ByteArray(288_044), phase) }
            assertThrows(IllegalArgumentException::class.java) { NativeReferencePolicy.requirePairedSource(ByteArray(825_644), phase) }
        }
    }
}
