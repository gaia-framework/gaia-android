package com.gaiaframework.gaia.feature.code

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeReply
import com.gaiaframework.gaia.core.designsystem.GaiaPageTheme
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DeviceApprovalTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun pairedDevicesNeedAnExplicitMatchAndSupportRemoval() {
        val id = "a".repeat(64)
        var state = "pending"
        val actions = mutableListOf<String>()
        val client =
            CodeClient { path, body ->
                when (path) {
                    "code/capabilities" -> CodeReply(200, """{"enabled":true,"version":1,"canReview":true,"canPair":true}""")
                    "code/devices", "code/devices/approve" -> {
                        if (body != null) {
                            actions.add(body)
                            state = if (path.endsWith("/approve")) "trusted" else "removed"
                        }
                        val item = """{"id":"$id","label":"Studio phone","platform":"android","state":"$state","canStayUntilRemoved":true,
                        "expiresAt":"2099-01-01T00:00:00Z","verificationCode":"001234"}"""
                        CodeReply(200, if (state == "removed") """{"devices":[]}""" else """{"devices":[$item]}""")
                    }
                    else -> CodeReply(200, """{"sessions":[]}""")
                }
            }
        val model = CodeViewModel(client)
        compose.setContent { GaiaTheme(darkTheme = false) { GaiaPageTheme { CodeScreen(model) } } }
        compose.onNodeWithContentDescription("Pair GAIA Code").performClick()
        compose.onNodeWithText("Paired devices").performScrollTo().performClick()
        compose.onNodeWithText("Studio phone · Android").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("001234").performScrollTo().assertIsDisplayed()
        assertEquals(0, actions.size)
        compose.onNodeWithText("Stay signed in until removed").performScrollTo().performClick()
        compose.onNodeWithText("Codes match · Approve").performScrollTo().performClick()
        compose.onNodeWithText("Verify again").performScrollTo().assertExists()
        assertEquals("""{"id":"$id","verificationCode":"001234","untilRemoved":true}""", actions.single())
        compose.onNodeWithText("Remove").performScrollTo().performClick()
        compose.onNodeWithText("Remove device").performScrollTo().performClick()
        compose.onNodeWithText("No paired devices.").assertExists()
        assertEquals(2, actions.size)
    }
}
