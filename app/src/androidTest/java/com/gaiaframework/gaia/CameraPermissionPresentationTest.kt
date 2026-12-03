package com.gaiaframework.gaia

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class CameraPermissionPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun explainsLocalAccessWithoutStartingCapture() = permission(false, 1f)

    @Test fun deniedAccessOffersSettingsAtLargeText() = permission(true, 2f)

    private fun permission(
        settings: Boolean,
        scale: Float,
    ) {
        var requests = 0
        compose.setContent { ParityTestSurface(settings, scale) { CameraLocalNetworkPermission(settings) { requests++ } } }
        val action = if (settings) "Open app settings" else "Allow local network access"
        compose
            .onNodeWithText(action)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.runOnIdle { assertEquals(1, requests) }
    }
}
