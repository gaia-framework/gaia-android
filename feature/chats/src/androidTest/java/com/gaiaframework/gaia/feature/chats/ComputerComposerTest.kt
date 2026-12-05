package com.gaiaframework.gaia.feature.chats

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.gaiaframework.gaia.core.domain.computers.ComputerRepository
import com.gaiaframework.gaia.core.model.computers.Computer
import com.gaiaframework.gaia.core.model.computers.ComputerInventory
import com.gaiaframework.gaia.core.ui.GaiaMessageInput
import com.gaiaframework.gaia.core.ui.MessageInputActions
import com.gaiaframework.gaia.core.ui.MessageInputState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ComputerComposerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun selectionAppearsAboveDraftAndCanReturnToDefault() {
        val writes = mutableListOf<String?>()
        val computer = Computer("desk", "Studio desktop", "ready", "local", null, null, null, null, null)
        val repository =
            object : ComputerRepository by unexpectedComputerRepository() {
                override suspend fun list(
                    conversationId: String?,
                    cursor: String?,
                ) = ComputerInventory(listOf(computer), null, null, writes.lastOrNull(), emptyList(), emptyList())

                override suspend fun setPreference(
                    computerId: String?,
                    conversationId: String?,
                ) {
                    assertEquals("chat", conversationId)
                    writes.add(computerId)
                }
            }
        compose.setContent {
            var target by remember { mutableStateOf<ComputerTarget?>(null) }
            CompositionLocalProvider(LocalComputerPicker provides remember { ComputerPickerViewModel(repository) }) {
                Column {
                    ComputerPicker(
                        ChatsUiState(selectedConversationId = "chat", computerTarget = target),
                        { target = it },
                        {},
                    ) { choose, desktop ->
                        GaiaMessageInput(
                            MessageInputState("Keep this draft", false, true),
                            MessageInputActions({}, {}, {}, {}, onChooseComputer = choose, onOpenDesktop = desktop),
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Studio desktop").assertDoesNotExist()
        compose.onNodeWithContentDescription("Add attachments or tools").performClick()
        compose.onNodeWithText("Open desktop").assertIsDisplayed()
        compose.onNodeWithText("Choose computer").performClick()
        compose.onNodeWithText("Studio desktop").performClick()
        compose.onNodeWithText("Studio desktop").assertIsDisplayed().performClick()
        compose.onNodeWithText("Installation default").performClick()
        compose.onNodeWithText("Studio desktop").assertDoesNotExist()
        compose.onNodeWithText("Keep this draft").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf("desk", null), writes) }
    }
}
