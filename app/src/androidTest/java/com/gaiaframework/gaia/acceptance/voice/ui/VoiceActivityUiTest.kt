package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceClarificationContext
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.model.VoiceTypedInput
import com.gaiaframework.gaia.core.ui.voice.LiveVoicePanel
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Rendered controls use the same authoritative actions as the call owner. */
@RunWith(AndroidJUnit4::class)
class VoiceActivityUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun completedTaskKeepsExplicitParentProgressInlineAndReasoningCollapsed() {
        val completed =
            task().copy(
                run = Run("calculator", "chat", RunStatus.COMPLETED),
                pendingApproval = null,
                partialContent =
                    listOf(
                        RunContent("intermediate_text", "First parent update", contentItemId = "subagent_update_one"),
                        RunContent("reasoning_text", "Hidden thought", contentItemId = "subagent_update_forged"),
                        RunContent("text", "Interleaved result"),
                        RunContent("intermediate_text", "Second parent update", contentItemId = "subagent_update_two"),
                        RunContent("text", "Final result"),
                    ),
            )
        compose.setContent {
            MaterialTheme {
                LiveVoicePanel(VoiceSessionState(sessionId = "call"), VoiceReviewState(tasks = listOf(completed)), {}, {})
            }
        }
        compose.onNodeWithContentDescription("Call activity").performClick()
        compose.onNodeWithTag("voice.activity.status").assertTextEquals("Completed")
        listOf("First parent update", "Interleaved result", "Second parent update", "Final result").forEach {
            compose.onNodeWithText(it).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithText("Hidden thought").assertDoesNotExist()
        compose.onNodeWithText("Progress updates").assertDoesNotExist()
        compose.onNodeWithText("Reasoning").performScrollTo().performClick()
        compose.onNodeWithText("Hidden thought").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun callControlsRemainVisibleWhenContentScrollsAtLargeText() {
        val controls = mutableListOf<VoiceControlAction>()
        val session =
            VoiceSessionState(
                connection = VoiceConnectionState.ACTIVE,
                live = true,
                sessionId = "call",
                recordingAllowed = true,
                muted = true,
                durationSeconds = 55,
                captions = listOf(VoiceCaption("caption", "message", "assistant", "A clear call caption", 1, 0, 1)),
            )
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                    Column(Modifier.width(320.dp).height(580.dp)) {
                        LiveVoicePanel(session, VoiceReviewState(), controls::add, {}, Modifier.fillMaxSize(), scrollContent = true)
                    }
                }
            }
        }

        compose.onNodeWithText("Ready").assertIsDisplayed()
        compose.onNodeWithText("0:55").assertIsDisplayed()
        compose.onNodeWithText("End call").assertIsDisplayed()
        compose.onNodeWithTag("voice-call-content").performScrollToNode(hasText("Live captions"))
        compose.onNodeWithText("End call").assertIsDisplayed().performClick()

        assertEquals(listOf(VoiceControlAction.End), controls)
    }

    @Test
    fun streamingTextKeepsTheEndOfTheCurrentCaptionInView() {
        var reply by mutableStateOf("Checking…")
        val previous = (1..8).map { VoiceCaption("caption-$it", "message-$it", "user", "Caption $it", 1, 0, 1) }
        compose.setContent {
            val call =
                VoiceSessionState(
                    connection = VoiceConnectionState.ACTIVE,
                    live = true,
                    sessionId = "call",
                    captions = previous + VoiceCaption("answer", "reply", "assistant", reply, 1, 0, 1),
                )
            MaterialTheme {
                Column(Modifier.width(320.dp).height(620.dp)) {
                    LiveVoicePanel(call, VoiceReviewState(), {}, {}, Modifier.fillMaxSize(), scrollContent = true)
                }
            }
        }
        compose.onNodeWithText("Checking…").assertIsDisplayed()
        val result = "The release needs your confirmation. ".repeat(35) + "Review step one of three to continue."
        compose.runOnIdle { reply = result }
        val caption = compose.onNodeWithText(result).assertIsDisplayed()
        val viewport = compose.onNode(hasScrollToIndexAction()).getUnclippedBoundsInRoot()
        assertTrue(caption.getUnclippedBoundsInRoot().bottom <= viewport.bottom)
        compose.onNodeWithText("End call").assertIsDisplayed()
    }

    @Test
    fun compactConversationPanelKeepsCallControlsVisibleWhileCaptionsScroll() {
        val controls = mutableListOf<VoiceControlAction>()
        val session =
            VoiceSessionState(
                connection = VoiceConnectionState.ACTIVE,
                live = true,
                sessionId = "call",
                recordingAllowed = true,
                captions = (1..12).map { VoiceCaption("caption-$it", "message-$it", "assistant", "Caption $it", 1, 0, 1) },
            )
        compose.setContent {
            MaterialTheme {
                Column(Modifier.width(320.dp).height(320.dp)) {
                    LiveVoicePanel(session, VoiceReviewState(), controls::add, {}, Modifier.fillMaxSize(), scrollContent = true)
                }
            }
        }

        compose.onNodeWithTag("voice-call-content").performScrollToNode(hasText("Live captions"))
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(11)
        compose.onNodeWithTag("voice-call-content").performScrollToNode(hasText("Caption 12"))
        compose.onNodeWithText("End call").assertIsDisplayed()
        compose.onNodeWithContentDescription("Mute mic").assertIsDisplayed().performClick()
        compose.onNodeWithText("End call").performClick()

        assertEquals(listOf(VoiceControlAction.Microphone(true), VoiceControlAction.End), controls)
    }

    @Test
    fun compactComposerPreservesFullCorrectionUntilAcknowledged() {
        val controls = mutableListOf<VoiceControlAction>()
        var session by mutableStateOf(VoiceSessionState(connection = VoiceConnectionState.ACTIVE, live = true, sessionId = "call"))
        val correction = "Correction: keep the current task, change the room to the kitchen, and wait for fresh exact approval. ".repeat(4)

        compose.setContent {
            MaterialTheme {
                LiveVoicePanel(session, VoiceReviewState(), controls::add, {}, Modifier.fillMaxSize(), scrollContent = true)
            }
        }

        compose.onNodeWithText("Type to GAIA").performScrollTo().performTextInput(correction)
        compose.onNodeWithContentDescription("Send").performScrollTo().performClick()

        assertEquals(listOf(VoiceControlAction.Text(correction, emptyList())), controls)

        compose.runOnIdle { session = session.copy(pendingText = true) }
        compose.onNodeWithText(correction).assertExists()
        compose.runOnIdle { session = session.copy(pendingText = false, acceptedText = correction.trim(), acceptedTextRevision = 1) }
        compose.onNodeWithText(correction).assertDoesNotExist()
    }

    @Test
    fun reconnectingKeepsMuteAndEndControlsWithoutPretendingReady() {
        val controls = mutableListOf<VoiceControlAction>()

        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                LiveVoicePanel(
                    VoiceSessionState(connection = VoiceConnectionState.INTERRUPTED, muted = true, outputMuted = true),
                    VoiceReviewState(),
                    controls::add,
                    {},
                )
            }
        }

        compose.onNodeWithText("Ready").assertDoesNotExist()
        compose.onNodeWithText("Reconnecting…").assertIsDisplayed()
        compose.onNodeWithContentDescription("Unmute mic").performClick()
        compose.onNodeWithContentDescription("Enable output").performClick()

        assertEquals(listOf(VoiceControlAction.Microphone(false), VoiceControlAction.Output(false)), controls)
    }

    @Test
    fun callLayoutVisualFixtures() {
        var dark by mutableStateOf(false)

        compose.setContent {
            GaiaTheme(darkTheme = dark, dynamicColor = false) {
                Surface(Modifier.fillMaxSize()) {
                    LiveVoicePanel(
                        VoiceSessionState(
                            connection = VoiceConnectionState.ACTIVE,
                            live = true,
                            sessionId = "call",
                            durationSeconds = 55,
                            recordingAllowed = true,
                            captions = listOf(VoiceCaption("caption", "message", "assistant", "I can check the weather for you.", 1, 0, 1)),
                        ),
                        VoiceReviewState(tasks = listOf(task())),
                        {},
                        {},
                        Modifier.fillMaxSize(),
                        scrollContent = true,
                    )
                }
            }
        }

        for (theme in listOf("light", "dark")) {
            compose.runOnIdle { dark = theme == "dark" }
            compose.onNodeWithText("End call").assertIsDisplayed()

            val bitmap = compose.onNodeWithTag("voice-call-controls").captureToImage().asAndroidBitmap()
            val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "voice-controls-$theme.png")
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val content = compose.onNodeWithTag("voice-call-content").captureToImage().asAndroidBitmap()
            val contentFile = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "voice-content-$theme.png")
            contentFile.outputStream().use { content.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun activityKeepsExactArgumentsAndDecisionsAfterDismissal() {
        val decisions = mutableListOf<VoiceReviewAction>()
        val controls = mutableListOf<VoiceControlAction>()
        var review by mutableStateOf(VoiceReviewState(tasks = listOf(task())))

        compose.setContent {
            MaterialTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    LiveVoicePanel(VoiceSessionState(sessionId = "call"), review, controls::add, decisions::add)
                }
            }
        }

        compose.onNodeWithText("Approve").assertDoesNotExist()
        compose.onNodeWithContentDescription("Call activity").performClick()
        compose.onNodeWithText("37").assertIsDisplayed()
        compose.onNodeWithText("8").assertIsDisplayed()
        compose.onNodeWithText("Approve").assertIsDisplayed()
        compose.onNodeWithText("Reject").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close activity").performClick()
        compose.onNodeWithText("Approve").assertDoesNotExist()

        assertTrue(controls.isEmpty())
        assertTrue(decisions.isEmpty())

        compose.onNodeWithContentDescription("Call activity").performClick()
        compose.onNodeWithText("Approve").performScrollTo().performClick()

        assertEquals(listOf(VoiceReviewAction.Approve("calculator", checkNotNull(task().pendingApproval))), decisions)

        compose.runOnIdle { review = review.copy(unconfirmedDecisions = setOf("calculator")) }
        compose.onNodeWithText("Approve").assertIsNotEnabled()
        compose.runOnIdle {
            review = review.copy(tasks = listOf(task().copy(run = Run("calculator", "chat", RunStatus.COMPLETED), pendingApproval = null)))
        }

        compose.onNodeWithText("Approve").assertDoesNotExist()
        compose.onNodeWithTag("voice.activity.status").assertTextEquals("Completed")

        assertTrue(controls.isEmpty())
    }

    @Test
    fun correctedTaskRendersOldCancelledAndNewCompletedInvocationWithExactArguments() {
        val decisions = mutableListOf<VoiceReviewAction>()
        val oldArguments = Json.parseToJsonElement("""{"left":19,"right":6,"operation":"multiply"}""")
        val newArguments = Json.parseToJsonElement("""{"left":19,"right":7,"operation":"multiply"}""")
        val completed =
            task().copy(
                run = Run("calculator", "chat", RunStatus.COMPLETED),
                pendingApproval = null,
                partialContent =
                    listOf(
                        RunContent(
                            type = "tool_invocation",
                            toolInvocationId = "old-call",
                            functionName = "calculator",
                            status = "cancelled",
                            displayArguments = oldArguments,
                        ),
                        RunContent(
                            type = "tool_invocation",
                            toolInvocationId = "corrected-call",
                            functionName = "calculator",
                            status = "completed",
                            displayArguments = newArguments,
                            displayResult = Json.parseToJsonElement("""{"result":133}"""),
                        ),
                    ),
            )
        compose.setContent {
            MaterialTheme {
                LiveVoicePanel(
                    VoiceSessionState(sessionId = "call"),
                    VoiceReviewState(tasks = listOf(completed)),
                    {},
                    decisions::add,
                )
            }
        }
        compose.onNodeWithContentDescription("Call activity").performClick()
        compose.onNodeWithTag("voice.activity.status").assertTextEquals("Completed")

        compose.onNodeWithTag("tool-details-old-call").performScrollTo().performClick()
        compose.onNodeWithTag("tool-details-corrected-call").performScrollTo().performClick()
        val pretty = Json { prettyPrint = true }
        val rows =
            listOf(
                "Cancelled",
                pretty.encodeToString(
                    kotlinx.serialization.json.JsonElement
                        .serializer(),
                    oldArguments,
                ),
                pretty.encodeToString(
                    kotlinx.serialization.json.JsonElement
                        .serializer(),
                    newArguments,
                ),
                pretty.encodeToString(
                    kotlinx.serialization.json.JsonElement
                        .serializer(),
                    Json.parseToJsonElement("""{"result":133}"""),
                ),
            )
        rows.forEach { text -> compose.onNodeWithText(text).performScrollTo().assertIsDisplayed() }
        val tops =
            rows.map { text ->
                compose
                    .onNodeWithText(text)
                    .fetchSemanticsNode()
                    .positionInRoot.y
            }

        assertTrue(
            "Exact old and corrected invocation fields remain in their own display order",
            tops.zipWithNext().all { (before, after) ->
                before <
                    after
            },
        )

        compose.onNodeWithText("Approve").assertDoesNotExist()
        compose.onNodeWithText("Reject").assertDoesNotExist()
        compose.onNodeWithText("Cancel task").assertDoesNotExist()
        compose.onNodeWithText("""{"result":114}""").assertDoesNotExist()

        assertTrue(decisions.isEmpty())
    }

    @Test
    fun terminalTasksDoNotOfferRetainedApprovalActions() {
        val decisions = mutableListOf<VoiceReviewAction>()
        var review by mutableStateOf(VoiceReviewState(tasks = listOf(task())))

        compose.setContent { MaterialTheme { LiveVoicePanel(VoiceSessionState(sessionId = "call"), review, {}, decisions::add) } }
        compose.onNodeWithContentDescription("Call activity").performClick()
        compose.onNodeWithText("Approve").assertIsDisplayed()

        for (status in listOf(RunStatus.CANCELLED, RunStatus.COMPLETED, RunStatus.FAILED)) {
            compose.runOnIdle { review = review.copy(tasks = listOf(task().copy(run = Run("calculator", "chat", status)))) }
            compose.onNodeWithText("Approve").assertDoesNotExist()
            compose.onNodeWithText("Reject").assertDoesNotExist()
            compose.onNodeWithText(status.name.lowercase().replaceFirstChar { it.titlecase() }).assertIsDisplayed()
        }

        assertTrue(decisions.isEmpty())
    }

    @Test
    fun conversationWithoutTasksHasNoActivity() {
        compose.setContent { MaterialTheme { LiveVoicePanel(VoiceSessionState(), VoiceReviewState(), {}, {}) } }
        compose.onNodeWithContentDescription("Call activity").assertDoesNotExist()
    }

    @Test
    fun concurrentActivityUsesUpdatedApprovalIdentityAndKeepsOtherTask() {
        val decisions = mutableListOf<VoiceReviewAction>()
        val controls = mutableListOf<VoiceControlAction>()
        val other =
            task().copy(
                run = Run("other", "chat", RunStatus.RUNNING),
                pendingApproval = task().pendingApproval?.copy(approvalRequestId = "other-approval", summary = "Other operation"),
            )
        var review by mutableStateOf(VoiceReviewState(tasks = listOf(task(), other)))

        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                LiveVoicePanel(VoiceSessionState(sessionId = "call"), review, controls::add, decisions::add)
            }
        }

        compose.onNodeWithContentDescription("Call activity").performClick()
        compose.onNodeWithText("Multiply numbers").performClick()
        compose.onNodeWithText("Approve").performScrollTo().performTouchInput { down(center) }
        compose.runOnIdle {
            review =
                review.copy(
                    tasks =
                        listOf(
                            task().copy(pendingApproval = task().pendingApproval?.copy(approvalRequestId = "revised-approval")),
                            other,
                        ),
                )
        }

        compose.onNodeWithText("Approve").performTouchInput { up() }
        compose.runOnIdle { assertTrue(decisions.isEmpty()) }
        compose.onNodeWithText("Approve").performScrollTo().performClick()

        assertEquals(listOf(VoiceReviewAction.Approve("calculator", checkNotNull(review.tasks.first().pendingApproval))), decisions)

        compose.onNodeWithText("Cancel task").performScrollTo().performClick()

        assertEquals(VoiceReviewAction.Cancel("calculator"), decisions.last())

        val back = compose.onNodeWithContentDescription("Back to tasks")
        if (compose.onAllNodes(hasText("Other operation")).fetchSemanticsNodes().isEmpty()) {
            back.assertIsDisplayed().performClick()
        } else {
            back.assertDoesNotExist()
        }
        compose.onNodeWithText("Other operation").assertIsDisplayed().performClick()
        compose.onNodeWithText("Reject").performScrollTo().performClick()

        assertEquals(VoiceReviewAction.Reject("other", checkNotNull(other.pendingApproval)), decisions.last())
        assertTrue(controls.isEmpty())
    }

    @Test
    fun clarificationKeepsDraftAndBlocksUnconfirmedResubmissionAtLargeText() {
        val decisions = mutableListOf<VoiceReviewAction>()
        val controls = mutableListOf<VoiceControlAction>()
        val clarification =
            task().copy(
                pendingApproval = null,
                statusDetail = "waiting_for_voice_context",
                voiceContext = VoiceClarificationContext("call", "task", 2, "hold", "Which room?"),
            )
        var review by mutableStateOf(VoiceReviewState(tasks = listOf(clarification)))
        val onReview: (VoiceReviewAction) -> Unit = { action ->
            decisions.add(action)
            if (action is VoiceReviewAction.AnswerDraft) {
                review = review.copy(answerDrafts = review.answerDrafts + (action.runId to action.text))
            }
        }

        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                MaterialTheme { LiveVoicePanel(VoiceSessionState(sessionId = "call"), review, controls::add, onReview) }
            }
        }

        compose.onNodeWithContentDescription("Call activity").performClick()
        compose.onNodeWithText("Which room?").assertIsDisplayed()
        compose.onNodeWithTag("voice.activity.sendAnswer").assertIsNotEnabled()
        compose.onNodeWithTag("voice.activity.answer").performTextInput("Kitchen")
        compose.onNodeWithTag("voice.activity.sendAnswer").performScrollTo().performClick()

        assertEquals(VoiceReviewAction.Answer("calculator", "Kitchen"), decisions.last())

        compose.runOnIdle { review = review.copy(unconfirmedAnswers = setOf("calculator")) }
        compose.onNodeWithTag("voice.activity.sendAnswer").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Close activity").performClick()
        compose.onNodeWithContentDescription("Call activity").performClick()
        compose.onNodeWithText("Kitchen").assertExists()
        compose.onNodeWithTag("voice.activity.sendAnswer").assertIsNotEnabled()

        assertEquals(1, decisions.count { it is VoiceReviewAction.Answer })
        assertTrue(controls.isEmpty())
    }

    @Test
    fun pendingApprovalHoldShowsItsAnswerAndRestoresApprovalOnlyAfterResolution() {
        val context = VoiceClarificationContext("call", "task", 2, "current-hold", "Which room?")
        val held =
            task().copy(
                run = Run("calculator", "chat", RunStatus.WAITING_FOR_APPROVAL),
                statusDetail = "waiting_for_approval",
                voiceContext = context,
            )
        val decisions = mutableListOf<VoiceReviewAction>()
        val controls = mutableListOf<VoiceControlAction>()
        var review by mutableStateOf(VoiceReviewState(tasks = listOf(held)))
        val onReview: (VoiceReviewAction) -> Unit = { action ->
            decisions.add(action)
            when (action) {
                is VoiceReviewAction.AnswerDraft ->
                    review = review.copy(answerDrafts = review.answerDrafts + (action.runId to action.text))
                is VoiceReviewAction.Answer ->
                    review = review.copy(unconfirmedAnswers = review.unconfirmedAnswers + action.runId)
                else -> Unit
            }
        }

        compose.setContent {
            MaterialTheme { LiveVoicePanel(VoiceSessionState(sessionId = "call", muted = true), review, controls::add, onReview) }
        }

        compose.onNodeWithContentDescription("Call activity").performClick()
        compose.onNodeWithText("Needs clarification").assertIsDisplayed()
        compose.onNodeWithText("37").assertIsDisplayed()
        compose.onNodeWithText("8").assertIsDisplayed()
        compose.onNodeWithText(context.question).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Approve").assertIsNotEnabled()
        compose.onNodeWithText("Reject").assertIsEnabled()
        compose.onNodeWithText("Cancel task").assertIsEnabled()
        compose.onNodeWithTag("voice.activity.answer").performScrollTo().performTextInput("Kitchen")

        // IME layout can move this dialog after text input; hide it without dismissing the sheet.
        compose.waitForIdle()
        onView(isRoot()).inRoot(isDialog()).perform(ViewActions.closeSoftKeyboard())
        compose.onNodeWithTag("voice.activity.sheet").assertIsDisplayed()
        compose
            .onNodeWithTag("voice.activity.sendAnswer")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        compose.runOnIdle {
            assertEquals(held.pendingApproval, review.tasks.single().pendingApproval)
            assertEquals(
                context.identity,
                review.tasks
                    .single()
                    .voiceContext
                    ?.identity,
            )
            assertEquals(
                listOf(VoiceReviewAction.Answer("calculator", "Kitchen")),
                decisions.filterIsInstance<VoiceReviewAction.Answer>(),
            )
            assertTrue(decisions.none { it is VoiceReviewAction.Approve })
        }
        compose.onNodeWithTag("voice.activity.sheet").assertIsDisplayed()
        compose.onNodeWithTag("voice.activity.sendAnswer").assertIsNotEnabled()

        compose.onNodeWithContentDescription("Close activity").performClick()
        compose.onNodeWithContentDescription("Call activity").performClick()
        compose.onNodeWithTag("voice.activity.sendAnswer").assertIsNotEnabled()
        compose.onNodeWithText("Approve").assertIsNotEnabled()
        compose.runOnIdle {
            review =
                review.copy(
                    tasks = listOf(held.copy(latestSequence = held.latestSequence + 1, voiceContext = null)),
                    unconfirmedAnswers = emptySet(),
                )
        }

        compose.onNodeWithTag("voice.activity.answer").assertDoesNotExist()
        compose.onNodeWithText("Needs approval").assertIsDisplayed()
        compose
            .onNodeWithText("Approve")
            .performScrollTo()
            .assertIsEnabled()
            .performClick()

        assertEquals(VoiceReviewAction.Approve("calculator", checkNotNull(task().pendingApproval)), decisions.last())
        assertEquals(1, decisions.count { it is VoiceReviewAction.Answer })
        assertTrue(controls.isEmpty())
    }

    @Test
    fun invalidOrTerminalApprovalContextsDoNotOfferHoldActions() {
        val context = VoiceClarificationContext("call", "task", 2, "current-hold", "Which room?")
        val held =
            task().copy(
                run = Run("calculator", "chat", RunStatus.WAITING_FOR_APPROVAL),
                statusDetail = "waiting_for_approval",
                voiceContext = context.copy(taskRevision = 0),
            )
        val actions = mutableListOf<VoiceReviewAction>()
        var review by mutableStateOf(VoiceReviewState(tasks = listOf(held)))

        compose.setContent {
            MaterialTheme { LiveVoicePanel(VoiceSessionState(sessionId = "call", muted = true), review, {}, actions::add) }
        }

        compose.onNodeWithContentDescription("Call activity").performClick()
        compose.onNodeWithTag("voice.activity.answer").assertDoesNotExist()
        compose.onNodeWithTag("voice.activity.sendAnswer").assertDoesNotExist()
        compose.onNodeWithText("Approve").assertIsEnabled()

        for (status in listOf(RunStatus.CANCELLED, RunStatus.COMPLETED, RunStatus.FAILED)) {
            compose.runOnIdle {
                review = review.copy(tasks = listOf(held.copy(run = held.run.copy(status = status), voiceContext = context)))
            }

            compose.onNodeWithTag("voice.activity.answer").assertDoesNotExist()
            compose.onNodeWithTag("voice.activity.sendAnswer").assertDoesNotExist()
            compose.onNodeWithText("Approve").assertDoesNotExist()
            compose.onNodeWithText("Reject").assertDoesNotExist()
            compose.onNodeWithText("Cancel task").assertDoesNotExist()
        }

        assertTrue(actions.isEmpty())
    }

    @Test
    fun typedInputAndImageOnlyInputAppearInTheSharedCallCaptions() {
        val session =
            VoiceSessionState(
                connection = VoiceConnectionState.ACTIVE,
                captions = listOf(VoiceCaption("spoken", "spoken-message", "assistant", "Earlier reply", 1, 0, 1)),
                typedInputs =
                    listOf(
                        VoiceTypedInput("typed", "Please get the weather", afterCaptionId = "spoken"),
                        VoiceTypedInput("images", "", listOf("image-a", "image-b"), "spoken"),
                    ),
            )
        val controls = mutableListOf<VoiceControlAction>()

        compose.setContent { MaterialTheme { LiveVoicePanel(session, VoiceReviewState(), controls::add, {}) } }
        compose.onNodeWithText("Please get the weather").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("2 images attached").performScrollTo().assertIsDisplayed()

        assertTrue(controls.isEmpty())
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Test
    fun endedCallActivityRemainsVisibleWithTheChatKeyboardOpen() {
        var draft by mutableStateOf("Unsent correction")
        var keyboardVisible = false

        compose.setContent {
            MaterialTheme {
                ApplyVoiceAcceptanceWindowPolicy()
                val visible = WindowInsets.isImeVisible
                SideEffect { keyboardVisible = visible }
                Column(Modifier.fillMaxSize().imePadding()) {
                    LiveVoicePanel(
                        VoiceSessionState(connection = VoiceConnectionState.IDLE, sessionId = "call"),
                        VoiceReviewState(tasks = listOf(task())),
                        {},
                        {},
                        Modifier.heightIn(max = 320.dp),
                        scrollContent = true,
                    )
                    Spacer(Modifier.weight(1f))
                    OutlinedTextField(draft, { draft = it }, Modifier.testTag("retained-draft"))
                }
            }
        }

        compose.onNodeWithTag("retained-draft").performClick().assertIsFocused()

        // Floating keyboards are visible without reserving a bottom inset.
        compose.waitUntil(10_000) { keyboardVisible }

        compose.onNodeWithContentDescription("Call activity").revealVoiceControl(compose).performClick()
        compose.onNodeWithContentDescription("Close activity").performClick()
        compose.runOnIdle { assertEquals("Unsent correction", draft) }
    }

    private fun task() =
        RunRecovery(
            run = Run("calculator", "chat", RunStatus.RUNNING),
            latestSequence = 1,
            partialContent = emptyList(),
            pendingApproval =
                PendingRunApproval(
                    "approval",
                    "Multiply numbers",
                    Json.parseToJsonElement(
                        """[{"providerCallId":"call","toolName":"calculator","summary":"Multiply numbers","displayArguments":{"value":{"left":37,"right":8,"operation":"multiply"}}}]""",
                    ),
                ),
        )
}
