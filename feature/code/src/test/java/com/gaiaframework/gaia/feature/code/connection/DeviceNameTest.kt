package com.gaiaframework.gaia.feature.code.connection

import org.junit.Assert.assertEquals
import org.junit.Test

class DeviceNameTest {
    @Test
    fun namesPlatformsWithoutDuplicatingExistingLabels() {
        assertEquals("Studio · iPad", deviceName("Studio", "ipados"))
        assertEquals("Android", deviceName(null, "android"))
        assertEquals("Web browser", deviceName("", "web"))
        assertEquals("Lab · iPhone", deviceName("Lab", "ios"))
        assertEquals("Home · Mac", deviceName("Home", "macos"))
        assertEquals("Windows", deviceName(null, "windows"))
        assertEquals("Studio IPAD", deviceName("Studio IPAD", "ipados"))
        assertEquals("Lab · OtherOS", deviceName("Lab", "OtherOS"))
        assertEquals("Temporary pairing", deviceName(null, null))
    }
}
