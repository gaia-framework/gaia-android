package com.gaiaframework.gaia.feature.chats

import androidx.activity.ComponentActivity
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.chat.AgentTeamRepository
import com.gaiaframework.gaia.core.domain.chat.SubagentRepository
import com.gaiaframework.gaia.core.domain.chat.TeamChange
import com.gaiaframework.gaia.core.domain.chat.TeamPresetState
import com.gaiaframework.gaia.core.domain.features.MediaRepository
import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamAttempt
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AgentTeamEvent
import com.gaiaframework.gaia.core.model.AgentTeamEvents
import com.gaiaframework.gaia.core.model.AgentTeamLimits
import com.gaiaframework.gaia.core.model.AgentTeamNote
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.model.AgentTeamRole
import com.gaiaframework.gaia.core.model.AgentTeamSummary
import com.gaiaframework.gaia.core.model.AgentTeamTask
import com.gaiaframework.gaia.core.model.Assistant
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.MediaItem
import com.gaiaframework.gaia.core.model.MediaPage
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.TeamChoice
import com.gaiaframework.gaia.core.ui.GaiaDialogContent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AgentTeamAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun reviewChecksExactAttemptWithoutApprovingTools() {
        val child =
            ChildTaskFixture().apply {
                worker = worker.copy(name = "Investigator", model = "openai/gpt-6", currentRunId = null, latestRunStatus = "completed")
                childRun = childRun.copy(subagentId = "child", status = RunStatus.COMPLETED, resultMessageId = "result")
                val item = RunContent("file", mediaId = "report", fileName = "test-report.txt")
                exactMessages =
                    listOf(
                        ConversationMessage("result", 1, "assistant", null, listOf(item), null, "child-conversation", runId = "child-run"),
                    )
            }
        val workers =
            object : SubagentRepository by child {
                override suspend fun list(
                    parentRunId: String,
                    cursor: String?,
                ) = child.list(parentRunId, cursor).copy(team = AgentTeamSummary("Investigate exports", 3, "active"))
            }
        val fixture = TeamFixture()
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            model =
                SubagentsViewModel(workers, child, child, fixture, TeamMediaFixture())
        }
        compose.setContent { GaiaTheme { SubagentsDialog("conversation", "parent", {}, {}, model) } }
        try {
            compose.waitUntil(10_000) {
                model.board
                    ?.state
                    ?.value
                    ?.board != null
            }
            // Keep the fixture clock deterministic while the dialog animates and switches tabs.
            compose.runOnIdle {
                model.stopObserving()
                model.board?.stop()
            }
            compose.onNodeWithText("Investigate exports").assertIsDisplayed()
            capture("plan")
            compose.onNodeWithText("1 peer message").performClick()
            compose.onNodeWithText("Use the empty sample.").assertIsDisplayed()
            compose.onNodeWithText("Plan").performClick()
            compose.onNodeWithText("Activity").performClick()
            compose.onNodeWithText("Peer messages").assertIsDisplayed()
            compose.onNodeWithText("A → B · Retrieved").assertIsDisplayed()
            capture("activity")
            compose.onNodeWithText("Agents").performClick()
            compose.onNodeWithText("Investigator", substring = true).assertIsDisplayed()
            capture("agents")
            compose.onNodeWithText("Plan").performClick()
            compose.onNodeWithTag("AgentTeamPlan").performScrollToNode(hasText("Accept"))
            compose.onNodeWithText("Accept").performClick()
            compose.onNodeWithText("Reason").performTextInput("Confirmed the input")
            compose.onNodeWithText("Finding 1 (optional)").performScrollTo().performTextInput("Reproduce with a header and no rows.")
            compose.onNodeWithText("Reproduce with a header and no rows.").assertExists()
            compose.onNodeWithText("Choose evidence for finding 1").activateEditorAction(scroll = true)
            compose.onNodeWithText("test-report.txt").performClick()
            compose.onNodeWithText("Media Library").performClick()
            compose.onNodeWithText("processing.csv").assertDoesNotExist()
            compose.onNodeWithText("Load more files").performClick()
            compose.onNodeWithText("sample.csv").performClick()
            capture("evidence")
            compose.onNodeWithText("Use selected files (2/4)").performClick()
            compose.onNodeWithText("sample.csv").performScrollTo().assertIsDisplayed()
            capture("review")
            compose.onNodeWithText("Confirm acceptance").performClick()
            compose.waitUntil(10_000) { fixture.decision != null }
            assertEquals(
                "child-run",
                fixture.decision
                    ?.task
                    ?.attempts
                    ?.single()
                    ?.childRunId,
            )
            assertEquals("Confirmed the input", fixture.decision?.reason)
            assertEquals(
                "Reproduce with a header and no rows.",
                fixture.decision
                    ?.findings
                    ?.single()
                    ?.text,
            )
            assertEquals(
                listOf("report", "sample"),
                fixture.decision
                    ?.findings
                    ?.single()
                    ?.mediaIds,
            )
            assertNull(child.approved)
        } finally {
            compose.runOnIdle { model.clearPrivateState() }
        }
    }

    @Test
    fun savedAssistantEditorRetainsFailedDraftAndUsesConfirmedPreset() {
        val assistant = Assistant("qa", "Export specialist", null, "openai/gpt-6", null)
        val catalog = AgentTeamCatalog(true, presets = emptyList(), limits = AgentTeamLimits(2, 2, 3, false, 0))
        val state =
            mutableStateOf(
                ChatsUiState(
                    delegationEnabled = true,
                    agentTeam = TeamChoice(),
                    assistants = listOf(assistant),
                    teamPresets = TeamPresetState(catalog),
                ),
            )
        var failed = false
        compose.setContent {
            GaiaTheme {
                AlertDialog(
                    onDismissRequest = {},
                    title = { Text("Chat options") },
                    text = {
                        GaiaDialogContent {
                            TeamDelegationOptions(state.value) { action ->
                                val current = state.value
                                when (action) {
                                    is ChatsAction.TeamPresets -> {
                                        val draft = checkNotNull(action.change).value
                                        val saved = draft.copy(id = "saved", revision = draft.revision + 1)
                                        val status =
                                            if (!failed) {
                                                failed = true
                                                current.teamPresets.copy(error = "Try again")
                                            } else {
                                                TeamPresetState(
                                                    catalog.copy(presets = listOf(saved)),
                                                    receipt = TeamChoice("saved"),
                                                    generation = saved.revision,
                                                )
                                            }
                                        state.value = current.copy(teamPresets = status)
                                    }
                                    is ChatsAction.DelegationChanged -> state.value = current.copy(agentTeam = action.team)
                                    else -> error("Unexpected settings action")
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = {}) { Text("Done") } },
                )
            }
        }
        compose.onNodeWithText("New team").performScrollTo().performClick()
        compose.onNodeWithText("Team name").performTextInput("Export team")
        compose.onNodeWithText("Role 1").performTextInput("Investigator")
        compose.onNodeWithTag("choice-picker-Assistant for role 1").activateEditorAction(scroll = true)
        compose.onNodeWithText("Export specialist").performClick()
        compose.onNodeWithText("Add role").activateEditorAction(scroll = true)
        compose.onNodeWithText("Role 2").performScrollTo().performTextInput("Reviewer")
        val save = compose.onNodeWithText("Save and use team")
        save.activateEditorAction()
        // The underlying settings dialog also shows the error. Wait for the editor's own message.
        val failure = compose.onNode(hasText("Try again") and hasAnySibling(hasText("Save and use team")))
        compose.waitUntil(5_000) { failure.isDisplayed() }
        compose.onNodeWithText("Reviewer").assertExists()
        save.activateEditorAction()
        compose.waitUntil(5_000) { state.value.effectiveTeam?.presetId == "saved" }
        compose.onNodeWithText("Investigator · Export specialist").performScrollTo().assertIsDisplayed()
        capture("settings")
        compose.onNodeWithText("Edit roles").performScrollTo().performClick()
        compose.onNodeWithText("Investigator").assertIsDisplayed()
        capture("editor")
        compose.onNodeWithText("Investigator").performScrollTo().performTextReplacement("Researcher")
        compose.onNodeWithText("Save team").activateEditorAction()
        compose.onNodeWithText("Researcher · Export specialist").performScrollTo().assertIsDisplayed()
        assertEquals(
            2L,
            state.value.teamPresets.presets
                .single()
                .revision,
        )
    }

    // The IME can resize the dialog after scrolling or between pointer events.
    // Repeat only the scroll if needed, then activate the visible control exactly once.
    private fun SemanticsNodeInteraction.activateEditorAction(scroll: Boolean = false) {
        compose.waitUntil(5_000) {
            if (scroll) performScrollTo()
            isDisplayed()
        }
        assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
    }

    private fun selectTeamOption(label: String) {
        val option = compose.onNodeWithText(label)
        option.assertIsOff().activateEditorAction(scroll = true)
        option.assertIsOn()
    }

    @Test
    fun unplannedTeamIsDiscoverableBeforeTheFirstWorkerExists() {
        val child = ChildTaskFixture()
        val workers =
            object : SubagentRepository by child {
                override suspend fun list(
                    parentRunId: String,
                    cursor: String?,
                ) = child.list(parentRunId, cursor).copy(items = emptyList(), teamMode = true)
            }
        val fixture = TeamFixture()
        lateinit var model: SubagentsViewModel
        InstrumentationRegistry.getInstrumentation().runOnMainSync { model = SubagentsViewModel(workers, child, child, fixture) }
        val state =
            ChatsUiState(
                selectedConversationId = "conversation",
                activeRunId = "parent",
                delegationEnabled = true,
                agentTeam = TeamChoice(),
            )
        assertEquals(listOf("parent"), state.unanchoredSubagentParents())
        compose.setContent {
            GaiaTheme {
                ConversationSubagents(state, {}, model) {
                    ConversationRunSubagents(model, "parent")
                }
            }
        }
        try {
            compose.waitUntil(10_000) { model.state.value.isTeam }
            compose.onNodeWithText("Agent Team").performClick()
            compose.waitUntil(10_000) {
                model.board
                    ?.state
                    ?.value
                    ?.creating != null
            }
            compose.onNodeWithText("Start a plan").performClick()
            compose.onNodeWithText("Plan objective").performTextInput("Investigate exports")
            compose.onNodeWithText("Role name").performScrollTo().performTextInput("Investigator")
            compose.onNodeWithText("Instructions").performScrollTo().performTextInput("Find the smallest failing input.")
            compose.onNodeWithText("Acceptance criteria").performScrollTo().performTextInput("Share a reproducible sample.")
            selectTeamOption("Allow peer messages")
            capture("start")
            compose.onNodeWithText("Create plan").activateEditorAction()
            compose.waitUntil(10_000) {
                model.board
                    ?.state
                    ?.value
                    ?.board != null
            }
            val command = checkNotNull(fixture.start)
            assertEquals("Investigate exports", command.objective)
            assertEquals(command.role.key, command.task.role)
            assertTrue(command.task.allowMessages)
        } finally {
            compose.runOnIdle { model.clearPrivateState() }
        }
    }

    @Test
    fun followUpSelectsTwoPrerequisitesAndUsesFreshWorker() {
        val board = runBlocking { TeamFixture().board("parent") }
        var change: TeamChange.FollowUp? = null
        compose.setContent {
            GaiaTheme { TeamTaskEditor(board, null, {}) { change = it as TeamChange.FollowUp } }
        }
        compose.onNodeWithText("Instructions").performTextInput("Verify both tasks")
        compose.onNodeWithText("Acceptance criteria").performTextInput("Share the test output")
        selectTeamOption("A · Investigator · Review")
        selectTeamOption("B · Engineer · Waiting")
        selectTeamOption("Allow peer messages")
        capture("dependencies")
        compose.onNodeWithText("Add to plan").activateEditorAction()
        val result = checkNotNull(change)
        assertEquals(listOf("A", "B"), result.task.dependsOn)
        assertEquals(result.task.role, result.freshRole?.key)
        assertNull(result.freshRole?.subagentId)
        assertTrue(result.task.allowMessages)
    }

    private fun capture(stage: String) {
        val runner = InstrumentationRegistry.getInstrumentation()
        val prefix = InstrumentationRegistry.getArguments().getString("nativeScreenshotPrefix") ?: return
        compose.mainClock.advanceTimeBy(400L)
        compose.waitForIdle()
        runner.uiAutomation.waitForIdle(250, 3_000)
        val bitmap = checkNotNull(runner.uiAutomation.takeScreenshot())
        val file = java.io.File(runner.targetContext.getExternalFilesDir(null), "$prefix-$stage.png")
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}

private class TeamFixture : AgentTeamRepository {
    @Volatile var decision: TeamChange.Review? = null

    @Volatile var start: TeamChange.Start? = null
    private val timestamp = "2026-12-23T10:00:00Z"
    private val attempt = AgentTeamAttempt(1, "child", "child-run", "completed", "A header without rows reproduces the issue.")
    private val investigate =
        AgentTeamTask(
            "A",
            "research",
            "Find the smallest failing input.",
            "Share a reproducible sample.",
            emptyList(),
            3,
            "review",
            attempts = listOf(attempt),
        )
    private val fix = AgentTeamTask("B", "fix", "Repair the export.", "Verify the sample.", listOf("A"), 1, "waiting")

    override suspend fun board(root: String) =
        AgentTeam(
            root,
            "Investigate exports",
            3,
            "active",
            listOf(AgentTeamRole("research", "Investigator"), AgentTeamRole("fix", "Engineer")),
            listOf(investigate, fix),
            1,
            listOf(AgentTeamNote("1", "A", "B", "Use the empty sample.", timestamp, timestamp)),
            AgentTeamLimits(8, 4, 3, true, 8),
        )

    override suspend fun events(
        root: String,
        after: Long,
    ) = AgentTeamEvents(
        listOf(AgentTeamEvent(1, 3, "review_requested", "Investigator", timestamp, "A", childRunId = "child-run", attempt = 1)),
    )

    override suspend fun submit(
        root: String,
        change: TeamChange,
        key: String,
    ) {
        if (change is TeamChange.Start) start = change else decision = change as TeamChange.Review
    }

    override suspend fun catalog() = AgentTeamCatalog(true, messaging = true)

    override suspend fun save(
        preset: AgentTeamPreset,
        key: String,
    ) = error("Unexpected save")

    override suspend fun delete(
        preset: AgentTeamPreset,
        key: String,
    ) = error("Unexpected deletion")
}

private class TeamMediaFixture : MediaRepository {
    override suspend fun mediaPage(
        query: String?,
        type: String?,
        cursor: String?,
        oldestFirst: Boolean,
    ): MediaPage {
        val file = MediaItem("sample", "sample.csv", "file", null, null, status = "ready")
        return if (cursor == null) {
            MediaPage(
                listOf(
                    file.copy(id = "pending", name = "processing.csv", status = "processing"),
                    file.copy(id = "baseline", name = "baseline.csv"),
                ),
                nextCursor = "more",
            )
        } else {
            MediaPage(listOf(file, file.copy(id = "outline", name = "report-outline.pdf")))
        }
    }

    override suspend fun removeFromLibrary(id: String) = error("Not used")

    override suspend fun media(id: String) = error("Not used")

    override suspend fun delete(id: String) = error("Not used")

    override suspend fun export(id: String) = error("Not used")

    override suspend fun clearPrivateState() = Unit
}
