package com.gaiaframework.gaia

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunRecovery
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.ui.ToolInvocationDetails
import com.gaiaframework.gaia.feature.chats.VoiceHistoryDialog
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

class LiveTaskPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightToolDetailsKeepExactInputAndResult() = toolDetails(false, 1f)

    @Test fun darkLargeTextToolDetailsKeepExactInputAndResult() = toolDetails(true, 2f)

    @Test fun lightHistoryKeepsTaskNavigationAndApproval() = history(false, 1f)

    @Test fun darkLargeTextHistoryKeepsTaskNavigationAndApproval() = history(true, 2f)

    private fun toolDetails(
        dark: Boolean,
        scale: Float,
    ) {
        val input = Json.parseToJsonElement("""{"operation":"multiply","left":37,"right":8,"context":{"note":"Keep every field"}}""")
        val result = Json.parseToJsonElement("""{"result":296}""")
        val pretty = Json { prettyPrint = true }
        compose.setContent {
            GaiaTheme(darkTheme = dark) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                    Column(Modifier.width(320.dp).verticalScroll(rememberScrollState()).testTag("tool-fixture")) {
                        ToolInvocationDetails(
                            RunContent(
                                type = "tool_invocation",
                                toolInvocationId = "tool",
                                functionName = "Calculator",
                                status = "completed",
                                displayArguments = input,
                                displayResult = result,
                            ),
                        )
                    }
                }
            }
        }
        compose.onNodeWithText("Input").assertDoesNotExist()
        compose.onNodeWithTag("tool-details-tool").performClick()
        compose.onNodeWithText(pretty.encodeToString(JsonElement.serializer(), input)).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(pretty.encodeToString(JsonElement.serializer(), result)).performScrollTo().assertIsDisplayed()
        capture("tool-fixture", "tool-details-$dark")
        compose.onNodeWithTag("tool-details-tool").performScrollTo().performClick()
        compose.onNodeWithText("Result").assertDoesNotExist()
        compose.onNodeWithText("Calculator").assertIsDisplayed()
    }

    private fun history(
        dark: Boolean,
        scale: Float,
    ) {
        val actions = mutableListOf<VoiceReviewAction>()
        var closed = false
        val waiting =
            RunRecovery(
                run = Run("task", "chat", RunStatus.RUNNING),
                latestSequence = 1,
                partialContent = emptyList(),
                pendingApproval =
                    PendingRunApproval(
                        "approval",
                        "Multiply numbers",
                        Json.parseToJsonElement(
                            """[{"toolName":"calculator","providerCallId":"call","summary":"Multiply numbers","displayArguments":{"value":{"left":37,"right":8}}}]""",
                        ),
                    ),
            )
        val finished =
            RunRecovery(
                run = Run("finished", "chat", RunStatus.COMPLETED),
                pendingApproval = null,
                latestSequence = 1,
                partialContent =
                    listOf(
                        RunContent(type = "tool_invocation", functionName = "Earlier task", toolInvocationId = "earlier"),
                        RunContent(type = "reasoning_text", text = "**Task planning summary**"),
                        RunContent(type = "text", text = "**Task result: 42**"),
                    ),
            )
        compose.setContent {
            GaiaTheme(darkTheme = dark) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                    VoiceHistoryDialog(
                        VoiceSessionState(sessionId = "saved-call"),
                        VoiceReviewState(tasks = listOf(waiting, finished)),
                        actions::add,
                        { closed = true },
                    )
                }
            }
        }
        compose.onNodeWithContentDescription("Call activity").performClick()
        compose.onNodeWithText("37").performScrollTo().assertIsDisplayed()
        capture("voice.activity.sheet", "activity-approval-$dark")
        compose.onNodeWithText("Approve").performScrollTo().performClick()
        assertEquals(listOf(VoiceReviewAction.Approve("task", checkNotNull(waiting.pendingApproval))), actions)
        val back = compose.onNodeWithContentDescription("Back to tasks")
        if (compose.onAllNodesWithText("Earlier task").fetchSemanticsNodes().isEmpty()) {
            back.assertIsDisplayed().performClick()
        } else {
            back.assertDoesNotExist()
        }
        compose.onNodeWithText("Earlier task").assertIsDisplayed()
        capture("voice.activity.sheet", "activity-list-$dark")
        compose.onNodeWithText("Earlier task").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Task result: 42").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Task planning summary").assertDoesNotExist()
        compose.onNodeWithText("Reasoning").performScrollTo().performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Task planning summary").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Reasoning").performScrollTo().performClick()
        compose.onNodeWithText("Task planning summary").assertDoesNotExist()
        compose.onNodeWithText("Approve").assertDoesNotExist()
        compose.onNodeWithContentDescription("Close activity").performClick()
        compose.onNodeWithContentDescription("Close call details").performClick()
        assertTrue(closed)
        assertEquals(1, actions.size)
    }

    private fun capture(
        tag: String,
        name: String,
    ) {
        if (Build.VERSION.SDK_INT < 28) return

        val bitmap = compose.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
