package com.gaiaframework.gaia

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.UiSelector
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import java.security.MessageDigest
import java.util.UUID

internal fun saveFixtureToDownloads(
    compose: ComposeContentTestRule,
    bytes: ByteArray,
    extension: String,
) {
    val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    val fileName = "gaia-document-acceptance-${UUID.randomUUID()}.$extension"
    // The activity transition crosses from Compose into the system picker.
    var field: UiObject2? = null
    compose.waitUntil(10_000) {
        field = device.findObject(By.clazz("android.widget.EditText"))
        field != null
    }
    checkNotNull(field) { "System document picker filename field unavailable" }.text = fileName
    // The acceptance device uses the local Downloads provider, never a cloud/account destination.
    val roots = device.findObject(By.desc("Show roots"))
    if (roots != null) {
        roots.click()
        device.waitForIdle()
        // The API37 picker rebuilds drawer nodes after opening roots. Use
        // a selector-backed object so the click looks up the current node.
        val downloads = device.findObject(UiSelector().resourceId("android:id/title").text("Downloads"))
        check(downloads.waitForExists(5_000)) { "System document picker Downloads root unavailable" }
        downloads.click()
        device.waitForIdle()
    }
    checkNotNull(device.wait(Until.findObject(By.res("android:id/button1")), 5_000)).click()
    val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    val target = "/sdcard/Download/$fileName"
    var saved = false
    // The system picker returns outside Compose's driver. waitUntil pumps its
    // scheduler as well as waiting for the real asynchronous file write, which
    // can take longer than 15 seconds on a hosted API 26 emulator.
    compose.waitUntil(30_000) {
        saved = device.executeShellCommand("sha256sum $target").startsWith(hash)
        saved
    }
    assertTrue("The system-picked document must contain the original bytes", saved)
    // Remove only this test's uniquely named synthetic document; never user-created media.
    check(fileName.startsWith("gaia-document-acceptance-") && !fileName.contains('/'))
    device.executeShellCommand("rm $target")
}
