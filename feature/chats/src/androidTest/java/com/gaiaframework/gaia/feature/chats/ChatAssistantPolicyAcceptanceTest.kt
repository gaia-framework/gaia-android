package com.gaiaframework.gaia.feature.chats

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.domain.features.AssistantRepository
import com.gaiaframework.gaia.core.model.Assistant
import com.gaiaframework.gaia.core.model.ChatDraft
import com.gaiaframework.gaia.core.model.NewAssistant
import com.gaiaframework.gaia.core.model.VoiceSessionState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the native inherited-policy error/retry states without an account or provider. */
@RunWith(AndroidJUnit4::class)
class ChatAssistantPolicyAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun inheritedPermissionFailureBlocksSendUntilFreshPolicyLoadsAndExplicitOptOutRemainsAvailable() {
        val fixture = AssistantPolicyFixture()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val state = MutableStateFlow(ChatsUiState(selectedAssistantId = "assistant", assistants = listOf(fixture.saved), draft = "Task"))
        val loader = ChatAssistantPolicyLoader(fixture)
        InstrumentationRegistry.getInstrumentation().runOnMainSync { loader.load(scope, state, "assistant") }
        compose.setContent {
            val current by state.collectAsState()
            MaterialTheme {
                CompositionLocalProvider(LocalComputerPicker provides remember { inertComputerPicker() }) {
                    ConversationDetailPane(
                        current,
                        ChatVoicePanelBinding(
                            VoiceSessionState(),
                            com.gaiaframework.gaia.core.domain.voice
                                .VoiceReviewState(),
                            {
                            },
                            {},
                        ),
                        ChatAttachmentLaunchers(ChatFilePicker({}, {}, {}, {}, false), {}, {}),
                        {},
                        onAction = { action ->
                            state.value = ChatActionReducer.reduce(state.value, action, ChatDraft(null, "")).state
                            if (action is ChatsAction.SelectAssistant) loader.load(scope, state, action.id)
                        },
                    )
                }
            }
        }
        try {
            compose.waitUntil(10_000) { state.value.errorMessage != null }
            compose.onNodeWithContentDescription("Send message").assertIsNotEnabled()
            compose.onNodeWithContentDescription("Chat options").performClick()
            compose.onNodeWithText("Assistant permission unavailable.").assertIsDisplayed()
            compose.onNodeWithContentDescription("Allow delegation").assertDoesNotExist()
            fixture.fail = false
            compose.onNodeWithText("Retry assistant settings").performClick()
            compose.onNodeWithText("Loading assistant permission…").assertIsDisplayed()
            fixture.response.complete(fixture.saved.copy(delegationEnabled = true))
            compose.onNodeWithContentDescription("Allow delegation").assertIsOn().performClick()
            compose.onNodeWithContentDescription("Allow delegation").assertIsOff()
            compose.onNodeWithText("Done").performClick()
            compose.onNodeWithContentDescription("Send message").assertIsEnabled()
        } finally {
            scope.cancel()
        }
    }
}

private class AssistantPolicyFixture : AssistantRepository {
    val saved = Assistant("assistant", "Assistant", null, "model", "Instructions")
    var fail = true
    val response = CompletableDeferred<Assistant>()

    override suspend fun assistants(): List<Assistant> = listOf(saved)

    override suspend fun assistant(id: String): Assistant {
        check(!fail) { "Offline" }
        return response.await()
    }

    override suspend fun create(request: NewAssistant): Assistant = error("Not used")

    override suspend fun updateDelegation(
        id: String,
        enabled: Boolean,
    ): Assistant = error("Not used")

    override suspend fun delete(id: String) = error("Not used")
}
