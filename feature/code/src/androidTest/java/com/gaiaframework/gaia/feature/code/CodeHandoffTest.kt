package com.gaiaframework.gaia.feature.code

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeHandoff
import com.gaiaframework.gaia.feature.code.connection.OpenCode
import com.gaiaframework.gaia.feature.code.connection.codeIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/** Optional local two-APK test. The target account and HTTP peer are both synthetic. */
class CodeHandoffTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun missingBindingOffersManualInstructionsInsteadOfAnExternalRoute() {
        compose.setContent { OpenCode("handoff", null, enabled = true, canPair = true) }
        compose.onNodeWithText("Open in GAIA Code").assertDoesNotExist()
        compose.onNodeWithText("How to open in GAIA Code").performClick()
        compose.onNodeWithText("choose Pair", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Open this session manually").assertDoesNotExist()
    }

    @Test
    fun webFallbackUsesOnlyTheAdvertisedOriginAndId() {
        var url: String? = null
        val capture =
            object : UriHandler {
                override fun openUri(uri: String) {
                    url = uri
                }
            }
        compose.setContent {
            CompositionLocalProvider(LocalUriHandler provides capture) {
                OpenCode("session_1", null, enabled = true, webOrigin = "https://code.example.org")
            }
        }
        compose.onNodeWithText("Open GAIA Code on the web").performClick()
        compose.runOnIdle { assertEquals("https://code.example.org/?session=session_1", url) }
    }

    @Test
    fun sameSignatureSessionOnly() {
        val port = InstrumentationRegistry.getArguments().getString("pilotPort")
        assumeTrue(port != null)
        val client = CodeClient("http://127.0.0.1:$port/api/v1/") { _, _ -> error("No requests") }
        val route = requireNotNull(CodeHandoff.parse("handoff", client.handoffBinding))
        val intent = requireNotNull(compose.activity.packageManager.codeIntent(compose.activity.packageName, route))
        assertEquals(setOf(CodeHandoff.SESSION, CodeHandoff.BINDING), intent.extras?.keySet())
        assertNull(intent.data)
        compose.setContent { OpenCode("handoff", client.handoffBinding, true) }
        compose.onNodeWithText("Open in GAIA Code").performClick()
    }
}
