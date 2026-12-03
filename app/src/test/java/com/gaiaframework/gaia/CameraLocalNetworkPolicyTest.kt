package com.gaiaframework.gaia

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException

class CameraLocalNetworkPolicyTest {
    @Test fun publicCloudAddressesDoNotNeedLocalAccess() {
        assertFalse(cameraUsesLocalNetwork("wss://media.example.test") { listOf(ipv4(203, 0, 113, 4)) })
    }

    @Test fun privateDnsAnswersNeedLocalAccess() {
        assertTrue(cameraUsesLocalNetwork("wss://camera.example.test") { listOf(ipv4(203, 0, 113, 4), ipv4(192, 168, 1, 4)) })
    }

    @Test fun emulatorLoopbackAndPrivateRangesNeedLocalAccess() {
        for (address in listOf(ipv4(10, 0, 2, 2), ipv4(127, 0, 0, 1), ipv4(172, 16, 0, 4), ipv4(169, 254, 1, 2))) {
            assertTrue(cameraUsesLocalNetwork("ws://camera.example.test") { listOf(address) })
        }
    }

    @Test fun ipv6UniqueLocalAndLinkLocalNeedLocalAccess() {
        for (prefix in listOf(byteArrayOf(0xfd.toByte(), 0), byteArrayOf(0xfe.toByte(), 0x80.toByte()))) {
            val bytes = ByteArray(16)
            prefix.copyInto(bytes)
            bytes[15] = 1
            assertTrue(cameraUsesLocalNetwork("wss://camera.example.test") { listOf(InetAddress.getByAddress(bytes)) })
        }
    }

    @Test fun localNamesRemainExplicitEvenBeforeDnsIsAvailable() {
        for (host in listOf("localhost", "camera.local")) {
            assertTrue(cameraUsesLocalNetwork("ws://$host") { throw UnknownHostException() })
        }
    }

    @Test fun invalidOrUnresolvableEndpointsRemainTransportErrors() {
        assertFalse(cameraUsesLocalNetwork("not a url") { error("Must not resolve an invalid endpoint") })
        assertFalse(cameraUsesLocalNetwork("wss://media.example.test") { throw UnknownHostException() })
    }

    private fun ipv4(vararg parts: Int): InetAddress = InetAddress.getByAddress(parts.map(Int::toByte).toByteArray())
}
