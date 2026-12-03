package com.gaiaframework.gaia.core.data.features

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PrivateCameraCapturesTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `startup expiry and logout remove only owned camera handoffs`() {
        val cache = temporary.newFolder("cache")
        val root = File(cache, "chat_capture").apply { mkdirs() }
        val now = System.currentTimeMillis()
        val stale =
            File(root, "gaia-camera-old.jpg").apply {
                writeText("private")
                setLastModified(now - 700_000)
            }
        val recent = File(root, "gaia-camera-new.jpg").apply { writeText("private") }
        val userSaved = File(root, "photo.jpg").apply { writeText("keep") }
        cleanCameraCaptures(cache, false, now)
        assertFalse(stale.exists())
        assertTrue(recent.exists())
        cleanCameraCaptures(cache, false, now + 700_000)
        assertFalse(recent.exists())
        val logout = File(root, "gaia-camera-logout.jpg").apply { writeText("private") }
        cleanCameraCaptures(cache, true, now)
        assertFalse(logout.exists())
        assertTrue(userSaved.exists())
    }
}
