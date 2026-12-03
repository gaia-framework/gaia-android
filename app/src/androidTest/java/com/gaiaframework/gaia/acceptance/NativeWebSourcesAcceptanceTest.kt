package com.gaiaframework.gaia

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceApprovalDecisionStore
import com.gaiaframework.gaia.core.domain.voice.VoiceCallReview
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.ui.voice.LiveVoicePanel
import com.gaiaframework.gaia.feature.chats.ChatsAction
import com.gaiaframework.gaia.feature.chats.ChatsScreen
import com.gaiaframework.gaia.feature.chats.LocalComputerPicker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.lang.reflect.Proxy

/** Read-only candidate qualification. Only recorded Runs are read; no provider or voice call is created. */
class NativeWebSourcesAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<NativeWebSourcesFixtureActivity>()

    @Test
    fun savedCandidateHistoryRefreshAndVoiceResultHydration() {
        val arguments = InstrumentationRegistry.getArguments()
        val bridge = arguments.getString("nativeWebSourcesBridge")
        assumeTrue("An explicitly reversed disposable candidate bridge is required", bridge != null)

        val conversationId = checkNotNull(arguments.getString("nativeWebSourcesConversation"))
        val runId = checkNotNull(arguments.getString("nativeWebSourcesRun"))
        val messageId = checkNotNull(arguments.getString("nativeWebSourcesMessage"))
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val fixture =
            runBlocking {
                NativeImageLiveFixture.create(instrumentation.targetContext, checkNotNull(bridge), "openai/gpt-5.4-mini", emptyList())
            }
        val store = ViewModelStore()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

        try {
            val expected =
                runBlocking {
                    fixture.dependencies.conversations
                        .messages(conversationId)
                        .single { it.id == messageId }
                }

            assertTrue(checkNotNull(expected.webSources).entries.isNotEmpty())

            runBlocking {
                fixture.dependencies.settings.update(
                    fixture.dependencies.settings.settings
                        .first()
                        .copy(showToolInvocations = false),
                )
            }

            lateinit var model: com.gaiaframework.gaia.feature.chats.ChatsViewModel
            instrumentation.runOnMainSync {
                model = fixture.viewModel()
                store.put("web-sources-candidate", model)
            }

            val review =
                VoiceCallReview(
                    fixture.dependencies.runs,
                    unavailableMedia(),
                    fixture.dependencies.conversations,
                    object : VoiceApprovalDecisionStore {
                        override suspend fun pending(runId: String): String? = null

                        override suspend fun claim(
                            runId: String,
                            approvalId: String,
                        ): Boolean = error("No approval mutation")

                        override suspend fun clear(
                            runId: String,
                            approvalId: String,
                        ) = Unit
                    },
                )
            var voice by mutableStateOf(false)

            NativeWebSourcesFixtureActivity.content = {
                MaterialTheme {
                    if (voice) {
                        val state by review.state.collectAsStateWithLifecycle()
                        LiveVoicePanel(VoiceSessionState(sessionId = "recorded-task"), state, {}, {})
                    } else {
                        CompositionLocalProvider(LocalComputerPicker provides remember { fixture.computerPickerViewModel() }) {
                            ChatsScreen(initialRoute = "chat/$conversationId", viewModel = model)
                        }
                    }
                }
            }
            compose.waitUntil(30_000) {
                model.state.value.messages
                    .any { it.id == messageId } &&
                    !model.state.value.isLoadingMessages
            }
            assertEquals(
                expected.webSources,
                model.state.value.messages
                    .single { it.id == messageId }
                    .webSources,
            )
            openSources()
            compose.onAllNodesWithText("Cited in answer").onFirst().assertIsDisplayed()

            compose.activityRule.scenario.recreate()
            compose.onAllNodesWithText("Cited in answer").onFirst().assertIsDisplayed()
            instrumentation.runOnMainSync {
                compose.activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
            compose.waitUntil(10_000) {
                compose.activity.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            }

            compose.onAllNodesWithText("Cited in answer").onFirst().assertIsDisplayed()
            instrumentation.runOnMainSync {
                compose.activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            compose.waitUntil(10_000) {
                compose.activity.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
            }

            androidx.test.espresso.Espresso
                .pressBack()
            instrumentation.runOnMainSync { model.onAction(ChatsAction.Refresh) }
            compose.waitUntil(20_000) { !model.state.value.isLoadingMessages }
            assertEquals(
                expected.webSources,
                model.state.value.messages
                    .single { it.id == messageId }
                    .webSources,
            )
            openSources()
            androidx.test.espresso.Espresso
                .pressBack()

            // The real ended-call review fetches recovery, then canonical saved history.
            // Only its session selection is a fixture; no live audio/provider session is opened.
            review.bind(
                scope,
                MutableStateFlow(
                    VoiceSessionState(sessionId = "recorded-task", conversationId = conversationId, taskRunIds = listOf(runId)),
                ),
            )
            compose.waitUntil(20_000) {
                review.state.value.tasks
                    .singleOrNull()
                    ?.webSources == expected.webSources
            }
            assertEquals(
                messageId,
                review.state.value.tasks
                    .single()
                    .run.resultMessageId,
            )
            compose.runOnIdle { voice = true }
            compose.onNodeWithContentDescription("Call activity").performClick()
            openSources()
            compose.onAllNodesWithText("Cited in answer").onFirst().assertIsDisplayed()
            androidx.test.espresso.Espresso
                .pressBack()
        } finally {
            NativeWebSourcesFixtureActivity.content = null
            scope.cancel()
            instrumentation.runOnMainSync { store.clear() }
            fixture.close()
        }
    }

    private fun openSources() {
        compose.onNodeWithTag("web-sources-shortcut").performClick()
    }

    private fun unavailableMedia(): MediaRepository =
        Proxy.newProxyInstance(MediaRepository::class.java.classLoader, arrayOf(MediaRepository::class.java)) { _, _, _ ->
            error("Media is outside recorded Sources acceptance")
        } as MediaRepository
}
