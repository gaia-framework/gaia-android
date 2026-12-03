package com.gaiaframework.gaia

import android.webkit.WebView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComputerDesktopCompatibilityTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun obsoleteWebViewOffersAnUpdateBeforeOpeningTheDesktop() {
        val major = WebView.getCurrentWebViewPackage()?.versionName?.substringBefore('.')?.toIntOrNull()
        assumeTrue(major == null || major < 120)

        compose.setContent { ComputerDesktopScreen("desktop-compatibility-fixture") }
        compose.onNodeWithText("Update your WebView to open the desktop").assertIsDisplayed()
    }
}
