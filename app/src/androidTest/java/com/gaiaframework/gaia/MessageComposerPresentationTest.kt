package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.ui.GaiaMessageInput
import com.gaiaframework.gaia.core.ui.MessageInputActions
import com.gaiaframework.gaia.core.ui.MessageInputState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class MessageComposerPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun lightComposerKeepsAttachmentsSendAndCancellationReachable() = composer(dark = false, fontScale = 1f)

    @Test
    fun darkComposerKeepsControlsReachableAtLargeText() = composer(dark = true, fontScale = 2f)

    private fun composer(
        dark: Boolean,
        fontScale: Float,
    ) {
        val actions = mutableListOf<String>()
        compose.setContent {
            GaiaTheme(darkTheme = dark, dynamicColor = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                    var text by remember { mutableStateOf("") }
                    var sending by remember { mutableStateOf(false) }
                    Column(Modifier.width(320.dp)) {
                        GaiaMessageInput(
                            MessageInputState(text, sending, text.isNotBlank()),
                            MessageInputActions(
                                onTextChanged = { text = it },
                                onSubmit = {
                                    actions += if (sending) "stop" else text
                                    sending = !sending
                                },
                                onPhotos = { actions += "photos" },
                                onCamera = { actions += "camera" },
                            ),
                        )
                    }
                }
            }
        }

        compose.onNodeWithContentDescription("Send message").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Add attachments or tools").performClick()
        compose.onNodeWithText("Photos").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Add attachments or tools").performClick()
        compose.onNodeWithText("Camera").assertIsDisplayed().performClick()
        compose.onNodeWithText("Message GAIA").performTextInput("A multiline\nmessage")
        compose
            .onNodeWithContentDescription("Send message")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        compose.onNodeWithContentDescription("Add attachments or tools").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Stop response").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("photos", "camera", "A multiline\nmessage", "stop"), actions) }
    }
}
