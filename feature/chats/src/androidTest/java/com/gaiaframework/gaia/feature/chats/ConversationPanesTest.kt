package com.gaiaframework.gaia.feature.chats

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import org.junit.Rule
import org.junit.Test

class ConversationPanesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun listAndDetailShareExpandedSpaceAndActiveSessionsKeepFullWidth() {
        val fontScale = compose.activity.resources.configuration.fontScale
        val expanded = 900.dp * fontScale.coerceAtLeast(1f)
        val width = mutableStateOf(expanded)
        val showList = mutableStateOf(true)
        val allowSplit = mutableStateOf(true)
        compose.setContent {
            ConversationPanes(showList.value, allowSplit.value, {
                Box(Modifier.fillMaxWidth().testTag("conversation-list")) { Text("Conversation list") }
            }, Modifier.requiredWidth(width.value)) {
                Text("Conversation detail")
            }
        }

        compose.onNodeWithText("Conversation list").assertExists()
        compose.onNodeWithText("Conversation detail").assertDoesNotExist()
        compose.onNodeWithTag("conversation-list").assertWidthIsEqualTo(expanded)
        compose.runOnIdle { showList.value = false }
        compose.onNodeWithText("Conversation list").assertExists()
        compose.onNodeWithText("Conversation detail").assertExists()
        compose.runOnIdle { allowSplit.value = false }
        compose.onNodeWithText("Conversation list").assertDoesNotExist()
        compose.onNodeWithText("Conversation detail").assertExists()
        compose.runOnIdle {
            allowSplit.value = true
            width.value = 360.dp
        }
        compose.onNodeWithText("Conversation list").assertDoesNotExist()
        compose.runOnIdle { showList.value = true }
        compose.onNodeWithText("Conversation list").assertExists()
        compose.onNodeWithText("Conversation detail").assertDoesNotExist()
    }
}
