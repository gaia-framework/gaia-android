package com.gaiaframework.gaia

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage

// A dismissed Compose dialog can still own the platform window on API 26.
// Wait for the host to regain input focus and finish layout before the next tap.
internal fun ComposeTestRule.awaitVoiceHostWindow(label: String) {
    try {
        waitUntil(5_000) { hostWindowState().first }
        waitForIdle()
    } catch (error: Throwable) {
        captureVoiceWindowFailure(label, error)
        throw error
    }
}

// Focus can return before the keyboard and the scroll viewport finish resizing on API 26.
// Require the target to stay visible at the same window bounds across two layout observations.
internal fun ComposeTestRule.revealVoiceControl(
    label: String,
    control: SemanticsNodeInteraction,
): SemanticsNodeInteraction {
    var previous: Rect? = null
    try {
        waitUntil(5_000) {
            val bounds = control.visibleVoiceBounds()
            val stable = bounds != null && bounds == previous
            previous = bounds
            stable
        }
        return control.assertIsDisplayed()
    } catch (error: Throwable) {
        captureVoiceWindowFailure(label, error)
        throw error
    }
}

private fun SemanticsNodeInteraction.visibleVoiceBounds(): Rect? {
    if (!hostWindowState().first) return null
    performScrollTo()
    if (!isDisplayed()) return null
    return fetchSemanticsNode().boundsInWindow.takeUnless { it.isEmpty }
}

private fun hostWindowState(): Pair<Boolean, String> {
    var result = false to "No resumed test activity"
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    instrumentation.runOnMainSync {
        val activity =
            ActivityLifecycleMonitorRegistry
                .getInstance()
                .getActivitiesInStage(Stage.RESUMED)
                .singleOrNull { it.packageName == instrumentation.targetContext.packageName }
        val view = activity?.window?.decorView ?: return@runOnMainSync
        val visible = android.graphics.Rect()
        val globallyVisible = view.getGlobalVisibleRect(visible)
        val ime = ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime())
        val ready =
            view.hasWindowFocus() &&
                view.isAttachedToWindow &&
                view.isLaidOut &&
                !view.isLayoutRequested &&
                globallyVisible &&
                !visible.isEmpty
        result = ready to "focus=${view.hasWindowFocus()},attached=${view.isAttachedToWindow}," +
            "laidOut=${view.isLaidOut},layoutRequested=${view.isLayoutRequested},visible=$visible," +
            "size=${view.width}x${view.height},ime=$ime"
    }
    return result
}

internal fun ComposeTestRule.captureVoiceWindowFailure(
    label: String,
    error: Throwable,
) {
    val picker = runCatching { onNodeWithTag("choice-picker-$label").fetchSemanticsNode().boundsInRoot }.getOrNull()
    error.addSuppressed(IllegalStateException("Voice picker=$picker; ${hostWindowState().second}"))
    runCatching {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val image = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        val target = java.io.File(instrumentation.targetContext.getExternalFilesDir(null), "voice-settings-window-failure.png")
        target.outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }
}
