package com.gaiaframework.gaia.core.realtime.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NativeVoiceDeviceRateTest {
    @Test
    fun advertisedNativeRateAvoidsNarrowbandEmulatorProcessing() {
        assertEquals(48_000, nativeVoiceDeviceRate("48000"))
        assertEquals(24_000, nativeVoiceDeviceRate("24000"))
        assertEquals(44_100, nativeVoiceDeviceRate("44100"))
    }

    @Test
    fun missingMalformedAndUnsupportedPropertiesLeaveSdkDefaults() {
        listOf(null, "", "invalid", "0", "-48000", "8000", "96000", "2147483648").forEach {
            assertNull(nativeVoiceDeviceRate(it))
        }
    }
}
