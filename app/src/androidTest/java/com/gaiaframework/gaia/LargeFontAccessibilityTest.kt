package com.gaiaframework.gaia

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.feature.chats.RunApprovalCard
import com.gaiaframework.gaia.feature.shell.AdaptiveShell
import com.gaiaframework.gaia.feature.shell.TopLevelDestination
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Production Compose components with synthetic state; no account, provider, audio or OS changes. */
@RunWith(AndroidJUnit4::class)
class LargeFontAccessibilityTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun compactNavigationKeepsFullLabelsAndTouchTargetsAtFontTwo() {
        navigationAtFontTwo(320, 600)
    }

    @Test
    fun shortNavigationKeepsFullLabelsAndTouchTargetsAtFontTwo() {
        navigationAtFontTwo(360, 360)
    }

    @Test
    fun narrowApprovalActionsWrapWithoutSplittingLabelsAtFontTwo() {
        var approvals = 0
        var rejections = 0
        fixture(240, 420) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                RunApprovalCard(approval, false, { approvals += 1 }, { rejections += 1 })
            }
        }
        listOf("Approve", "Reject").forEach { label ->
            compose
                .onNodeWithText(label)
                .performScrollTo()
                .assertIsDisplayed()
                .assertHasClickAction()
            assertFullText(label, singleLine = true)
            assertTouchTarget(label)
        }
        compose.onNodeWithText("Approve").performScrollTo().performClick()
        compose.onNodeWithText("Reject").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, approvals)
            assertEquals(1, rejections)
        }
    }

    @Test
    fun submittingApprovalKeepsBothWrappedActionsDisabled() {
        fixture(240, 420) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                RunApprovalCard(approval, true, { error("Approval must stay disabled") }, { error("Reject must stay disabled") })
            }
        }
        listOf("Checking…", "Reject").forEach { label ->
            compose
                .onNodeWithText(label)
                .performScrollTo()
                .assertIsDisplayed()
                .assertIsNotEnabled()
            assertFullText(label, singleLine = true)
        }
    }

    private fun navigationAtFontTwo(
        width: Int,
        height: Int,
    ) {
        val selected = mutableStateOf(TopLevelDestination.HOME)
        fixture(width, height) {
            AdaptiveShell(selected.value, { selected.value = it }) {}
        }
        TopLevelDestination.entries.forEach { destination ->
            val label = InstrumentationRegistry.getInstrumentation().targetContext.getString(destination.labelResource)
            compose.onAllNodesWithText(label).assertCountEquals(1)
            compose.onNodeWithText(label).assertIsDisplayed().assertHasClickAction()
            assertFullText(label)
            assertTouchTarget(label)
            compose.onNodeWithText(label).performClick().assertIsSelected()
            compose.runOnIdle { assertEquals(destination, selected.value) }
        }
    }

    private fun fixture(
        width: Int,
        height: Int,
        content: @Composable () -> Unit,
    ) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) {
                GaiaTheme(dynamicColor = false) {
                    Box(Modifier.requiredSize(width.dp, height.dp).clipToBounds().testTag("fixture")) { content() }
                }
            }
        }
    }

    private fun assertFullText(
        label: String,
        singleLine: Boolean = false,
    ) {
        val layouts = mutableListOf<TextLayoutResult>()
        val text = compose.onNodeWithText(label, useUnmergedTree = true)
        text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        val bounds = text.fetchSemanticsNode().boundsInRoot
        val fixture = compose.onNodeWithTag("fixture").fetchSemanticsNode().boundsInRoot
        val geometry =
            "size=${layout.size}, paragraph=${layout.multiParagraph.width}x${layout.multiParagraph.height}, " +
                "overflowWidth=${layout.didOverflowWidth}, overflowHeight=${layout.didOverflowHeight}, " +
                "lines=${layout.lineCount}, bounds=$bounds, " +
                "constraints=${layout.layoutInput.constraints}, density=${layout.layoutInput.density}"
        // Simple Text semantics rebuilds a MultiParagraph at the maximum input width while
        // retaining the narrower painted layout size. Check the actual line extents instead
        // of hasVisualOverflow, which also counts that unused paragraph width as overflow.
        assertFalse("$label height overflows: $geometry", layout.didOverflowHeight)
        assertEquals("$label is truncated: $geometry", label.length, layout.getLineEnd(layout.lineCount - 1))
        repeat(layout.lineCount) { line ->
            assertFalse("$label is ellipsized: $geometry", layout.isLineEllipsized(line))
            assertTrue("$label starts outside its width: $geometry", layout.getLineLeft(line) >= 0f)
            assertTrue("$label ends outside its width: $geometry", layout.getLineRight(line) <= layout.size.width)
        }
        assertTrue("$label height is clipped", bounds.height + 1f >= layout.size.height)
        assertTrue("$label width is clipped", bounds.width + 1f >= layout.size.width)
        assertTrue(
            "$label escapes the fixture",
            fixture.contains(bounds.topLeft) &&
                fixture.contains(bounds.bottomRight - Offset(1f, 1f)),
        )
        if (singleLine) assertEquals("$label should wrap as a whole button", 1, layout.lineCount)
    }

    private fun assertTouchTarget(label: String) {
        val bounds = compose.onNodeWithText(label).fetchSemanticsNode().boundsInRoot
        val minimum = with(compose.density) { 48.dp.toPx() }
        assertTrue("$label target is too narrow", bounds.width + 1f >= minimum)
        assertTrue("$label target is too short", bounds.height + 1f >= minimum)
    }

    private val approval =
        PendingRunApproval(
            "synthetic-review",
            "Review the complete synthetic email.",
            Json.parseToJsonElement(
                """[{"toolName":"gmail_send","providerCallId":"mail-call","summary":"Send the synthetic email","requestedPayloadPreview":{
            "providerAccountId":"synthetic-account","senderAccount":{"providerAccountId":"synthetic-account","email":"sender@example.test"},
            "to":["recipient@example.test"],"cc":[],"bcc":[],"subject":"Synthetic approval","body":"Synthetic message.",
            "attachments":[],"digest":"${"a".repeat(64)}"}}]""",
            ),
        )
}
