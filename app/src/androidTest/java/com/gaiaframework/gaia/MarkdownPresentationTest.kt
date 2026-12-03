package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.NotificationItem
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.ui.ApprovalPreview
import com.gaiaframework.gaia.core.ui.GaiaMarkdown
import com.gaiaframework.gaia.core.ui.ToolInvocationDetails
import com.gaiaframework.gaia.feature.notifications.NotificationRow
import com.gaiaframework.gaia.feature.notifications.NotificationRowState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MarkdownPresentationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun lightMarkdownUsesNativeFormatting() = formatted(false, 1f)

    @Test fun darkLargeMarkdownUsesNativeFormatting() = formatted(true, 2f)

    private fun formatted(
        dark: Boolean,
        scale: Float,
    ) {
        val markdown =
            "# Result\n\nThe answer is **42**.\n\n- First item\n- Second item\n\n" +
                "```kotlin\nval answer = 42\n```\n\n| Name | Value |\n| --- | --- |\n| Result | 42 |"
        compose.setContent {
            GaiaTheme(darkTheme = dark) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                    Column(Modifier.width(340.dp).verticalScroll(rememberScrollState())) { GaiaMarkdown(markdown) }
                }
            }
        }
        awaitText("The answer is 42.")
        val text =
            compose
                .onNodeWithText("The answer is 42.")
                .fetchSemanticsNode()
                .config[SemanticsProperties.Text]
                .single()
        assertTrue(text.spanStyles.any { it.item.fontWeight == FontWeight.Bold && text.text.substring(it.start, it.end).contains("42") })
        compose.onNodeWithText("First item").assertExists()
        compose.onNodeWithText("val answer = 42", substring = true).performScrollTo().assertExists()
        compose.onNodeWithText("Value", substring = true).performScrollTo().assertExists()
        compose.onNodeWithText("**42**").assertDoesNotExist()
    }

    @Test fun longCodeAndWideTablesFitANarrowWindowAtLargeText() {
        val example = "val message = " + "wideColumn".repeat(18) + "END"
        val columns = (1..6).map { "Column $it" }
        val table =
            listOf(columns, columns.map { "---" }, columns.map { "Some longer value in $it" })
                .joinToString("\n") { it.joinToString(" | ", "| ", " |") }
        compose.setContent {
            GaiaTheme(darkTheme = true) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    Surface(Modifier.safeDrawingPadding().width(320.dp)) {
                        Column(
                            Modifier.verticalScroll(rememberScrollState()),
                        ) { GaiaMarkdown("```kotlin\n$example\n```\n\n$table\n\nEnd of reply") }
                    }
                }
            }
        }
        awaitText("End of reply")
        compose.onNodeWithText(example, substring = true).performScrollTo().assertIsDisplayed()
        val horizontal = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)
        val code = compose.onNode(horizontal and hasText(example, substring = true), useUnmergedTree = true)
        val range = code.fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]
        assertTrue(range.maxValue() > 0f)
        code.performSemanticsAction(SemanticsActions.ScrollBy) { it(range.maxValue(), 0f) }
        compose.waitUntil(5_000) { range.value() >= range.maxValue() - 1f }
        captureVisual("long-code")
        val lastCell = compose.onNodeWithText("Some longer value in Column 6", substring = true)
        lastCell.performScrollTo().assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        lastCell.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val cell = layouts.single()
        assertTrue(cell.lineCount > 1 && !cell.hasVisualOverflow)
        captureVisual("wide-table")
        compose.onNodeWithText("End of reply").performScrollTo().assertIsDisplayed()
    }

    @Test fun summariesDistinguishCallsToTheSameToolWithoutArguments() {
        val calls =
            Json.parseToJsonElement(
                """[{"toolName":"remind","providerCallId":"first","summary":"Remind the project team"},
                    {"toolName":"remind","providerCallId":"second","summary":"Remind the on-call engineer"}]""",
            )
        compose.setContent {
            GaiaTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ApprovalPreview(PendingRunApproval("id", "Review reminders", calls))
                }
            }
        }
        compose.onNodeWithText("Remind the project team").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Remind the on-call engineer").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("JSON details").assertDoesNotExist()
    }

    @Test fun emailApprovalShowsRecipientsBeforeOpeningRawDetails() {
        val digest = "a".repeat(64)
        val calls =
            Json.parseToJsonElement(
                """[{"toolName":"gmail_send","providerCallId":"send","summary":"Send email","requestedPayloadPreview":{
            "senderAccount":{"email":"sender@example.test","providerAccountId":"a"},"providerAccountId":"a",
            "to":["reader@example.test"],"cc":[],"bcc":[],"subject":"Trip itinerary","body":"Flight information",
            "attachments":[],"digest":"$digest"}}]""",
            )
        compose.setContent {
            GaiaTheme {
                Surface {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                    ) { ApprovalPreview(PendingRunApproval("id", "Send", calls)) }
                }
            }
        }
        compose.onNodeWithText("reader@example.test").assertIsDisplayed()
        compose.onNodeWithText("Trip itinerary").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("JSON details").performScrollTo().performClick()
        compose.onNodeWithText("senderAccount", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun streamingReplacementKeepsFinalContent() {
        var content by mutableStateOf("**Preparing")
        compose.setContent { GaiaTheme { GaiaMarkdown(content) } }
        compose.runOnIdle { content = "**Complete**\n\nFinal answer." }
        awaitText("Final answer.")
        compose.onNodeWithText("Complete").assertExists()
        compose.onNodeWithText("**Preparing").assertDoesNotExist()
    }

    @Test fun webLinksUseTheExistingHandlerAndUnsafeLinksStayInert() {
        val opened = mutableListOf<String>()
        compose.setContent {
            GaiaTheme { GaiaMarkdown("[Guide](https://example.test/guide) and [Unsafe](javascript:alert)", onOpenLink = opened::add) }
        }
        awaitText("Guide and Unsafe")
        val node = compose.onNodeWithText("Guide and Unsafe")
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        node.performTouchInput { click(layouts.single().getBoundingBox(1).center) }
        compose.runOnIdle { assertEquals(listOf("https://example.test/guide"), opened) }
        node.performTouchInput { click(layouts.single().getBoundingBox(11).center) }
        compose.runOnIdle { assertEquals(listOf("https://example.test/guide"), opened) }
    }

    @Test fun notificationPreviewIsPlainAndExpandedBodyIsFormatted() {
        val body = "The answer is **42**.\n\n" + "More *details* are available. ".repeat(25)
        val item = NotificationItem("markdown-notice", "Result", "Preview", body, false, false, "normal", null, null)
        var opened = 0
        compose.setContent {
            GaiaTheme {
                Column(Modifier.width(340.dp).verticalScroll(rememberScrollState())) {
                    NotificationRow(item, NotificationRowState(), {}, { opened++ }, {})
                }
            }
        }
        compose.onNodeWithText("The answer is 42.", substring = true).assertExists()
        compose.onNodeWithText("Show more").performScrollTo().performClick()
        awaitText("The answer is 42.")
        compose.onNodeWithText("**42**").assertDoesNotExist()
        compose.onNodeWithText("Show less").performScrollTo().performClick()
        assertEquals(0, opened)
    }

    private fun awaitText(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun toolDataRetainsLiteralMarkdownAndStructure() {
        val json = Json { prettyPrint = true }
        val input = Json.parseToJsonElement("""{"literal":"**42**","code":"a*b && x<y"}""")
        compose.setContent {
            GaiaTheme {
                ToolInvocationDetails(
                    RunContent("tool_invocation", functionName = "Test tool", toolInvocationId = "markdown", displayArguments = input),
                )
            }
        }
        compose.onNodeWithTag("tool-details-markdown").performClick()
        compose.onNodeWithText(json.encodeToString(JsonElement.serializer(), input)).assertExists()
    }
}
