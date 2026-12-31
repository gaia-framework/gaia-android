package com.gaiaframework.gaia.feature.chats

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeReply
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.ImageCatalog
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.VoiceSessionState
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A disposable transcript and transport exercise the real chat pane, SDK, polling and session navigation callback. */
@RunWith(AndroidJUnit4::class)
class ChatCodeAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val draftId = "b".repeat(64)
    private var launched: String? = null
    private var request: String? = null
    private var reviewed = false

    private val api =
        CodeClient { path, body ->
            when (path) {
                "code/capabilities" ->
                    CodeReply(
                        200,
                        """{"enabled":true,"version":1,"canCreate":true,"chatDelegation":true,"chatTasks":true,
                        "chatTaskPolicy":"confirm","models":["Atlas","Nova"],"model":"Atlas",
                        "targets":[{"id":"demo","name":"studio/calendar","host":"Managed Docker","branch":"main"}]}""",
                    )
                "code/sessions?origin=personal" -> CodeReply(200, """{"sessions":[${if (request == null) "" else session()}]}""")
                "code/sessions" -> {
                    check(request == null)
                    request = requireNotNull(body)
                    CodeReply(202, session())
                }
                else -> error("Unexpected Code route")
            }
        }

    private fun show(chat: ChatsUiState) {
        compose.setContent {
            val scope = rememberCoroutineScope()
            val controller = remember { ChatCodeController(api, scope) }
            GaiaTheme {
                Surface(Modifier.statusBarsPadding()) {
                    CompositionLocalProvider(LocalComputerPicker provides remember { inertComputerPicker() }) {
                        ConversationDetailPane(
                            chat,
                            ChatVoicePanelBinding(VoiceSessionState(), VoiceReviewState(), {}, {}),
                            ChatAttachmentLaunchers(ChatFilePicker({}, {}, {}, {}, false), {}, {}),
                            {},
                            {},
                        ) {
                            ChatCode(chat, controller, ChatCodeNavigation({ launched = it }, {}))
                        }
                    }
                }
            }
        }
    }

    @Test
    fun reviewStartAndOpenTask() {
        show(fixture())
        compose.onNodeWithText("Code · Review coding task").assertIsDisplayed()
        capture("draft")
        compose.onNodeWithText("Code · Review coding task").performClick()
        compose.onNodeWithText("Start task").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("choice-picker-Repository").performScrollTo().performClick()
        compose.onNodeWithText("studio/calendar").performClick()
        compose.onNodeWithTag("choice-picker-Code model").performScrollTo().performClick()
        compose.onNodeWithText("Nova").performClick()
        capture("review")
        val tools = compose.onNodeWithText("Tools for this chat")
        tools.performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        val manage = compose.onNodeWithText("Manage tasks in chat")
        manage
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)
            .assertIsOff()
            .performClick()
        manage.assertIsOn()
        compose.onNodeWithText("You’ll confirm each start, continuation or stop.").performScrollTo().assertIsDisplayed()
        capture("tools")
        tools.performClick()
        compose.onNodeWithText("Start task").performScrollTo().performClick()
        compose.onNodeWithText("Code · Running").assertIsDisplayed()
        assertTrue(request.orEmpty().contains(""""requestId":"draft-$draftId""""))
        assertTrue(request.orEmpty().contains(""""origin":"personal""""))
        assertTrue(request.orEmpty().contains(""""model":"Nova""""))
        capture("running")
        compose.runOnIdle { reviewed = true }
        compose.mainClock.advanceTimeBy(5500L)
        compose.waitUntil(16000L) {
            runCatching { compose.onNodeWithText("Code · Ready for review").fetchSemanticsNode() }.isSuccess
        }
        capture("complete")
        compose.onNodeWithText("Code · Ready for review").performClick()
        compose.onNodeWithText("Tasks in this chat").performScrollTo().assertIsDisplayed()
        capture("tasks")
        compose.onNodeWithContentDescription("Open Fix calendar navigation").performClick()
        compose.runOnIdle { assertEquals("session-1", launched) }
    }

    private fun fixture(): ChatsUiState {
        val chat = ConversationSummary("personal", "Calendar navigation", "Atlas", null, null, false, null, null, null, null)
        val tool =
            RunContent(
                "tool_invocation",
                toolId = "gaiaCodeDelegation",
                functionName = DRAFT_TOOL,
                status = "completed",
                displayResult =
                    Json.parseToJsonElement(
                        """{"value":{"status":"draft","id":"$draftId","task":"Fix keyboard navigation in the calendar and add a test."}}""",
                    ),
            )
        val user = RunContent("text", text = "Can you delegate the calendar keyboard fix? Please include a regression test.")
        val reply = RunContent("text", text = "I’ve drafted the task. Choose a repository and review the instructions before starting.")
        return ChatsUiState(
            selectedConversationId = chat.id,
            conversations = listOf(chat),
            selectedModel = chat.model,
            messages =
                listOf(
                    ConversationMessage("1", 1, "user", null, listOf(user), null, chat.id),
                    ConversationMessage("2", 2, "assistant", null, listOf(tool, reply), null, chat.id),
                ),
            imageCatalog =
                ImageCatalog(
                    chatModels = listOf(CatalogModel(chat.model, chat.model, "chat", supportsTools = true)),
                    codeChatFunctions = codeTools,
                ),
            showToolInvocations = false,
            showConversationList = false,
            isLoading = false,
        )
    }

    private fun session() =
        """{"id":"session-1","title":"Fix calendar navigation","origin":"personal","draftId":"$draftId","targetId":"demo",
        "repository":"studio/calendar","branch":"main","host":"Managed Docker","model":"Nova",
        "state":"${if (reviewed) "review" else "running"}","updatedAt":"2026-12-29T00:00:00Z","version":${if (reviewed) 2 else 1}}"""

    private fun capture(stage: String) {
        if (InstrumentationRegistry.getArguments().getString("codeScreenshots") != "true") return
        val runner = InstrumentationRegistry.getInstrumentation()
        compose.waitForIdle()
        android.os.SystemClock.sleep(800L)
        val bitmap = runner.uiAutomation.takeScreenshot()
        val file = java.io.File(runner.targetContext.cacheDir, "chat-code-$stage.png")
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        android.os.SystemClock.sleep(900L)
    }
}
