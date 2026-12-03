package com.gaiaframework.gaia.core.realtime.camera

import com.gaiaframework.gaia.core.model.CameraViewerGrant
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CameraViewerGrantPolicyTest {
    private val now = Instant.parse("2026-10-17T12:00:00Z")

    @Test fun `secure grants are bounded by expiry and redact credentials`() {
        val grant = grant("wss://media.example.test")
        assertTrue(validCameraViewerGrant(grant, false, now))
        assertFalse(grant.toString().contains("fixture-token"))
        assertFalse(validCameraViewerGrant(grant, false, now.plusSeconds(60)))
        assertFalse(validCameraViewerGrant(CameraViewerGrant(grant.websocketUrl, "", grant.expiresAt), false, now))
    }

    @Test fun `plain local transport is development only and cannot reach public hosts`() {
        assertTrue(validCameraViewerGrant(grant("ws://127.0.0.1:7880"), true, now))
        assertTrue(validCameraViewerGrant(grant("ws://192.168.1.5:7880"), true, now))
        assertFalse(validCameraViewerGrant(grant("ws://127.0.0.1:7880"), false, now))
        assertFalse(validCameraViewerGrant(grant("ws://media.example.test"), true, now))
        assertFalse(validCameraViewerGrant(grant("https://media.example.test"), true, now))
    }

    @Test fun `embedded credentials fragments and malformed expiry are rejected`() {
        assertFalse(validCameraViewerGrant(grant("wss://name:password@media.example.test"), false, now))
        assertFalse(validCameraViewerGrant(grant("wss://media.example.test/#token"), false, now))
        assertFalse(validCameraViewerGrant(CameraViewerGrant("wss://media.example.test", "fixture", "bad-date"), false, now))
    }

    private fun grant(url: String) = CameraViewerGrant(url, "fixture-token", "2026-10-17T12:01:00Z")
}
