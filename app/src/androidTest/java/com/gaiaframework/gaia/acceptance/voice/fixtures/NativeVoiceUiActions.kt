package com.gaiaframework.gaia

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.File

/** Scrolls content controls and waits for sheet dismissal and recomposition. */
internal fun SemanticsNodeInteraction.revealVoiceControl(compose: ComposeContentTestRule): SemanticsNodeInteraction {
    if (!isDisplayed()) {
        val scrollable =
            generateSequence(fetchSemanticsNode().parent) { it.parent }
                .any { it.config.contains(SemanticsActions.ScrollBy) }

        if (scrollable) performScrollTo()
    }

    try {
        compose.waitUntil(5_000) { isDisplayed() }
    } catch (error: Throwable) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val screenshot = File(instrumentation.targetContext.externalCacheDir, "native-voice-hidden-control.png")
        UiDevice.getInstance(instrumentation).takeScreenshot(screenshot)
        val node = fetchSemanticsNode()
        val geometry =
            generateSequence(node) { it.parent }
                .map { "${it.id}:${it.boundsInRoot}:${it.config.contains(SemanticsActions.ScrollBy)}" }
                .joinToString(";")
        throw AssertionError(
            "Voice control stayed hidden; screenshot=$screenshot; node/ancestor bounds and scrollability: $geometry",
            error,
        )
    }

    return assertIsDisplayed()
}

/** MainActivity enables edge-to-edge; disposable Compose activities must use the same inset policy. */
@Composable
internal fun ApplyVoiceAcceptanceWindowPolicy() {
    val activity = checkNotNull(LocalActivity.current as? ComponentActivity)
    DisposableEffect(activity) {
        activity.enableEdgeToEdge()
        onDispose { }
    }
}
