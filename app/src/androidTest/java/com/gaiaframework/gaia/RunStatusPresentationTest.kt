package com.gaiaframework.gaia

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.PendingRunApproval
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.feature.chats.ChatsUiState
import com.gaiaframework.gaia.feature.chats.ConversationTimeline
import com.gaiaframework.gaia.feature.chats.RunStatusRow
import com.gaiaframework.gaia.feature.settings.SettingsContent
import com.gaiaframework.gaia.feature.settings.SettingsUiState
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.Instant

class RunStatusPresentationTest {
    @get:Rule val compose = createComposeRule()
    private val completed =
        Run(
            "run",
            "chat",
            RunStatus.COMPLETED,
            createdAt = "2026-10-21T10:00:00Z",
            completedAt = "2026-10-21T10:02:00Z",
        )

    @Test fun completedDurationRemainsFixedWhenClockAdvancesAndInvalidTimeIsExplicit() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            FixtureSurface(dark = true) {
                Column(Modifier.width(320.dp)) {
                    RunStatusRow(completed)
                    RunStatusRow(completed.copy(id = "invalid", completedAt = null))
                }
            }
        }
        compose.onNodeWithText("Completed · 2m 00s").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(5000)
        compose.onNodeWithText("Completed · 2m 00s").assertIsDisplayed()
        compose.onNodeWithText("Completed · Duration unavailable").assertIsDisplayed()
        capture("duration-dark")
    }

    @Test fun runningAndWaitingRowsWrapWithinNarrowSurface() {
        val active = completed.copy(status = RunStatus.RUNNING, createdAt = Instant.now().minusSeconds(27).toString(), completedAt = null)
        compose.setContent {
            FixtureSurface {
                Column(Modifier.width(320.dp)) {
                    RunStatusRow(active)
                    RunStatusRow(active.copy(id = "approval", statusDetail = "waiting_for_approval"))
                    RunStatusRow(active.copy(id = "workspace", createdAt = null, statusDetail = "waiting_for_workspace"))
                }
            }
        }
        assertEquals(3, compose.onAllNodesWithContentDescription("Run status").fetchSemanticsNodes().size)
        compose.onNodeWithText("Preparing workspace · Duration unavailable").assertIsDisplayed()
        capture("active-waits")
    }

    @Test fun hidingStatusKeepsMessagesApprovalErrorsAndRecoveryVisible() {
        var state by mutableStateOf(
            ChatsUiState(
                selectedConversationId = "chat",
                isLoading = false,
                messages = listOf(message("first", "First segment")),
                runs = listOf(completed),
                activeRunId = "run",
                pendingApproval = PendingRunApproval("approval", "Review this action", null),
                errorMessage = "Retained failure",
                approvalRecoveryRequired = true,
            ),
        )
        compose.setContent {
            FixtureSurface {
                ConversationTimeline(state, 0, {}, {}, Modifier.width(360.dp).height(500.dp))
            }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Completed · 2m 00s"))
        assertEquals(1, compose.onAllNodesWithContentDescription("Run status").fetchSemanticsNodes().size)
        compose.onNodeWithText("First segment").assertIsDisplayed()
        capture("timeline-on")
        compose.runOnIdle { state = state.copy(showRunStatusAndDuration = false) }
        assertEquals(0, compose.onAllNodesWithContentDescription("Run status").fetchSemanticsNodes().size)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("First segment"))
        compose.onNodeWithText("First segment").assertIsDisplayed()
        capture("timeline-off")
        // Controls remain in the same timeline independently of the display preference.
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Review this action"))
        compose.onNodeWithText("Review this action").assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Approve"))
        compose.onNodeWithText("Approve").assertIsNotEnabled()
        compose.onNodeWithText("Reject").assertIsEnabled()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Recover run status"))
        compose.onNodeWithText("Recover run status").assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Retained failure"))
        compose.onNodeWithText("Retained failure").assertIsDisplayed()
        capture("retained-controls")
    }

    @Test fun blankCallSummaryKeepsRejectAvailableAndDisablesApproval() {
        val calls = Json.parseToJsonElement("""[{"toolName":"remind","providerCallId":"first","summary":"   "}]""")
        val state =
            ChatsUiState(
                selectedConversationId = "chat",
                isLoading = false,
                activeRunId = "run",
                pendingApproval = PendingRunApproval("approval", "Review the reminder", calls),
            )
        compose.setContent {
            FixtureSurface { ConversationTimeline(state, 0, {}, {}, Modifier.width(360.dp).height(500.dp)) }
        }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Approve"))
        compose.onNodeWithText("Approve").assertIsNotEnabled()
        compose.onNodeWithText("Reject").assertIsEnabled()
    }

    @Test fun generalPreferenceStartsOnAndUsesExplicitSettingsSave() {
        var state by mutableStateOf(SettingsUiState(isLoading = false, modelCatalogLoading = false))
        compose.setContent {
            FixtureSurface { SettingsContent(state, { state = settingsFixtureAction(state, it) }) }
        }
        val label = compose.onNodeWithText("Show run status and duration")
        val toggle = compose.onNodeWithContentDescription("Show run status and duration")
        label.performScrollTo().assertIsDisplayed()
        toggle.performScrollTo()
        toggle.assertIsOn()
        capture("general-on")
        toggle.performClick().assertIsOff()
        label.performScrollTo().assertIsDisplayed()
        toggle.performScrollTo()
        capture("general-off")
        compose.runOnIdle {
            assertTrue(state.hasUnsavedChanges)
            assertTrue(state.savedSettings.showRunStatusAndDuration)
        }
        toggle.performClick().assertIsOn()
        label.performScrollTo().assertIsDisplayed()
        toggle.performScrollTo()
        capture("general-on-again")
        toggle.performClick().assertIsOff()
        compose.onNodeWithTag("settings-save").performClick()
        compose.runOnIdle { assertTrue(state.isSaving) }
        capture("general-saving")
    }

    @Composable
    private fun FixtureSurface(
        dark: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        GaiaTheme(darkTheme = dark, dynamicColor = false) {
            Surface(Modifier.fillMaxSize()) {
                Box(Modifier.safeDrawingPadding().padding(12.dp)) { content() }
            }
        }
    }

    private fun capture(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val label = InstrumentationRegistry.getArguments().getString("gaiaRunStatusCapture") ?: return
        require(label in setOf("normal", "large"))
        val directory = File(instrumentation.targetContext.cacheDir, "run-status-visual/$label").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { output ->
            check(
                compose
                    .onRoot()
                    .captureToImage()
                    .asAndroidBitmap()
                    .compress(Bitmap.CompressFormat.PNG, 100, output),
            )
        }
    }

    private fun message(
        id: String,
        text: String,
    ) = ConversationMessage(id, null, "assistant", null, listOf(RunContent("text", text = text)), null, "chat", runId = "run")
}
