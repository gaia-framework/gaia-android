package com.gaiaframework.gaia.feature.chats

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.chat.TeamChange
import com.gaiaframework.gaia.core.domain.chat.TeamPresetChange
import com.gaiaframework.gaia.core.domain.chat.TeamPresetState
import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamArtifact
import com.gaiaframework.gaia.core.model.AgentTeamAttempt
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AgentTeamKnowledge
import com.gaiaframework.gaia.core.model.AgentTeamKnowledgeArtifact
import com.gaiaframework.gaia.core.model.AgentTeamLimits
import com.gaiaframework.gaia.core.model.AgentTeamNote
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.model.AgentTeamRole
import com.gaiaframework.gaia.core.model.AgentTeamTask
import com.gaiaframework.gaia.core.model.CatalogModel
import com.gaiaframework.gaia.core.ui.LocalOpenSavedMedia
import com.gaiaframework.gaia.core.ui.TeamManager
import com.gaiaframework.gaia.core.ui.TeamOptions
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TeamCoordinationAcceptanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val links = TeamLinks(emptyList(), { emptyList() }, null) {}
    private val attempt = AgentTeamAttempt(2, "tester", "child", "completed")
    private val task =
        AgentTeamTask(
            "A",
            "qa",
            "Test",
            "Verify",
            emptyList(),
            2,
            "review",
            attempts = listOf(attempt),
            requiredFindings = listOf("count"),
            requiredArtifacts = listOf("report"),
        )
    private val review = AgentTeamTask("B", "review", "Check the results", "Read report", listOf("A"), 1, "waiting")
    private val timestamp = "2026-12-23T10:00:00Z"
    private val artifact =
        AgentTeamArtifact("report", 2, "Test report", "Three passed", taskKey = "A", childRunId = "child", createdAt = timestamp)
    private val board =
        AgentTeam(
            "root",
            "Review",
            3L,
            "active",
            listOf(AgentTeamRole("qa", "Tester"), AgentTeamRole("review", "Reviewer")),
            listOf(review, task),
            1L,
            strategy = "hybrid",
            artifacts = listOf(artifact.copy(version = 1, text = "Two passed", childRunId = "old"), artifact),
        )

    @Test
    fun templateEditorSavesNestedTaskWithAssignedRole() {
        val catalog = AgentTeamCatalog(true, coordinationVersion = 1, limits = AgentTeamLimits(8, 8, 3, true, 8))
        val options = TeamOptions(TeamPresetState(catalog), emptyList(), true, null, true)
        var saved: TeamPresetChange? = null
        compose.setContent {
            GaiaTheme {
                Box(Modifier.safeDrawingPadding()) {
                    TeamManager(options, {}) { saved = it }
                }
            }
        }
        compose.onNodeWithText("New team").performClick()
        compose.onNodeWithText("Fallback models (0)").assertDoesNotExist()
        compose.onNodeWithText("Team name").performTextInput("Verification")
        compose.onNodeWithText("Role 1").performScrollTo().performTextInput("Analyst")
        compose.onNodeWithText("Objective").performScrollTo().performTextInput("Check totals")
        compose.onNodeWithText("Add template task").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Task key").performTextInput("verify")
        compose.onNodeWithText("Instructions").performScrollTo().performTextInput("Count the items")
        compose.onNodeWithText("Acceptance criteria").performScrollTo().performTextInput("Count recorded")
        compose.onNodeWithText("Evidence and resource requirements").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Require a structured result").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Keep task").assertIsNotEnabled()
        compose.onNodeWithText("Field 1 name").performScrollTo().performTextInput("total")
        compose.onNodeWithText("Model request limit").performScrollTo().performTextInput("4")
        compose.onNodeWithText("Keep task").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("verify · Analyst").performScrollTo().assertExists()
        compose.onNodeWithText("Save team").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            val team = checkNotNull(saved).value
            assertEquals(team.roles.single().key, team.tasks.single().role)
            assertEquals("Check totals", team.objective)
            assertEquals(
                listOf("total"),
                team.tasks
                    .single()
                    .resultSchema
                    ?.required,
            )
            assertEquals(4, team.tasks.single().maxRequests)
        }
    }

    @Test
    fun ownerSelectsToolModelsInOrderAndOptsIntoProjectKnowledge() {
        val role = AgentTeamRole("qa", "Tester", fallbackModels = listOf("example/a"))
        val preset = AgentTeamPreset("p", "Project checks", listOf(role), 1)
        val catalog = AgentTeamCatalog(true, coordinationVersion = 2, presets = listOf(preset))
        val models =
            listOf(
                CatalogModel("example/a", "First", "llm", true),
                CatalogModel("example/b", "Second", "llm", true),
                CatalogModel("example/c", "No tools", "llm", false),
            )
        val options = TeamOptions(TeamPresetState(catalog), emptyList(), true, null, true, projectId = "project", models = models)
        var saved: TeamPresetChange? = null
        compose.setContent { GaiaTheme { Box(Modifier.safeDrawingPadding()) { TeamManager(options, {}) { saved = it } } } }
        compose.onNodeWithText("Edit team").performClick()
        compose.onNodeWithTag("choice-picker-Add fallback model").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithTag("choice-example/c").assertDoesNotExist()
        compose.onNodeWithTag("choice-example/a").assertDoesNotExist()
        compose.onNodeWithTag("choice-example/b").performClick()
        compose.onNodeWithText("Move up").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Reuse project knowledge").assertDoesNotExist()
        compose.onNodeWithText("Limit this team to this project").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Reuse project knowledge").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Save team").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            val team = checkNotNull(saved).value
            assertEquals(true, team.shareKnowledge)
            assertEquals("project", team.projectId)
            assertEquals(listOf("example/b", "example/a"), team.roles.single().fallbackModels)
        }
    }

    @Test
    fun unscopingProjectClearsKnowledgeConsent() {
        val preset = AgentTeamPreset("p", "Project checks", board.roles, 1, projectId = "project", shareKnowledge = true)
        val catalog = AgentTeamCatalog(true, coordinationVersion = 2, presets = listOf(preset))
        val options = TeamOptions(TeamPresetState(catalog), emptyList(), true, null, true, projectId = "project")
        var saved: TeamPresetChange? = null
        compose.setContent { GaiaTheme { Box(Modifier.safeDrawingPadding()) { TeamManager(options, {}) { saved = it } } } }
        compose.onNodeWithText("Edit team").performClick()
        compose.onNodeWithText("Limit this team to this project").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Reuse project knowledge").assertDoesNotExist()
        compose.onNodeWithText("Save team").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            val team = checkNotNull(saved).value
            assertEquals(false, team.shareKnowledge)
            assertEquals(null, team.projectId)
        }
    }

    @Test
    fun sharedAndExclusiveKeysCannotOverlap() {
        val current = task.copy(resources = listOf("docs"))
        var saved: TeamChange.FollowUp? = null
        compose.setContent {
            GaiaTheme { TeamTaskEditor(board.copy(coordinationVersion = 2), current, {}) { saved = it as TeamChange.FollowUp } }
        }
        val reads = compose.onNodeWithText("Shared read resources (up to 8)")
        reads.performScrollTo().performTextInput("docs")
        compose.onNodeWithText("Save task").assertIsNotEnabled()
        reads.performScrollTo().performTextReplacement("inputs")
        compose.onNodeWithText("Save task").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
        compose.runOnIdle {
            assertEquals(listOf("docs"), saved?.task?.resources)
            assertEquals(listOf("inputs"), saved?.task?.readResources)
        }
    }

    @Test
    fun workspaceLabelsPriorRunBeforeShowingArtifactSnapshot() {
        val previous =
            AgentTeamKnowledge(
                "prior",
                "task",
                "summary",
                "Accepted evidence",
                listOf(
                    AgentTeamKnowledgeArtifact("report", 7, "Verification", "Prior content"),
                ),
            )
        compose.setContent { GaiaTheme { TeamWorkspace(board.copy(knowledge = listOf(previous)), links) } }
        compose.onNodeWithText("Prior content").assertDoesNotExist()
        compose.onNodeWithText("Project knowledge (1)").performClick()
        compose.onNodeWithText("Task task · Run prior").assertExists()
        compose.onNodeWithText("Accepted evidence").assertExists()
        compose.onNodeWithText("report · Version 7").assertExists()
        compose.onNodeWithText("Prior content").assertExists()
    }

    @Test
    fun attemptReportsActualModelAndFallbackReason() {
        val used = attempt.copy(model = "example/b", fallbackReason = "provider_unavailable")
        compose.setContent { GaiaTheme { Column { TeamAttempts(task.copy(attempts = listOf(used)), links) } } }
        compose.onNodeWithText("example/b").assertExists()
        compose.onNodeWithText("Provider unavailable").assertExists()
    }

    @Test
    fun evidenceGatesAcceptanceAndExcludesStaleVersions() {
        var saved: TeamChange.Review? = null
        compose.setContent {
            GaiaTheme { links.TeamReview(board, task, "accept", {}) { saved = it as TeamChange.Review } }
        }
        val action = compose.onNodeWithText("Confirm acceptance")
        compose.onNodeWithText("Reason").performScrollTo().performTextInput("Verified")
        action.assertIsNotEnabled()
        compose.onNodeWithText("Required · count").performScrollTo().performTextInput("Three")
        action.assertIsNotEnabled()
        compose.onNodeWithText("Test report · report v1").assertDoesNotExist()
        compose.onNodeWithText("Preview report v2").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Three passed").assertExists()
        action.assertIsNotEnabled()
        compose.onNodeWithText("Test report · report v2").performScrollTo().performClick()
        action.assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(listOf("report"), saved?.findings?.single()?.artifactKeys) }
    }

    @Test
    fun workspaceOpensSavedMediaFromTheExactRevision() {
        var opened: String? = null
        val earlier = artifact.copy(version = 1, mediaIds = listOf("old"))
        val current = artifact.copy(mediaIds = listOf("new"))
        compose.setContent {
            GaiaTheme {
                CompositionLocalProvider(LocalOpenSavedMedia provides { opened = it }) {
                    TeamWorkspace(board.copy(artifacts = listOf(earlier, current)), links)
                }
            }
        }
        compose.onNodeWithText("Open evidence file 1").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("new", opened) }
    }

    @Test
    fun compareWorkspaceRevisions() {
        compose.setContent { GaiaTheme { TeamWorkspace(board, links) } }
        compose.onNodeWithText("Three passed").assertExists()
        compose.onNodeWithText("Compare with version 1").performScrollTo().performClick()
        compose.onNodeWithText("Two passed").assertExists()
        compose.onNodeWithText("Hide previous version").performScrollTo().performClick()
        compose.onNodeWithText("Two passed").assertDoesNotExist()
    }

    @Test
    fun reviewQueueShowsTheAttemptResultAndModel() {
        val current = task.copy(attempts = listOf(attempt.copy(model = "example/worker", result = "Verified 14 rows")))
        compose.setContent { GaiaTheme { TeamReviews(board.copy(tasks = listOf(current)), links, false) {} } }
        compose.onNodeWithText("Verified 14 rows").assertExists()
        compose.onNodeWithText("example/worker").assertExists()
        compose.onNodeWithText("Accept").assertDoesNotExist()
    }

    @Test
    fun dependenciesExposeWorkUnlockedByPrerequisite() {
        compose.setContent { GaiaTheme { DependencyMap(board, links) } }
        compose.onNodeWithText("A · Tester · Review").performClick()
        compose.onNodeWithText("Unlocks").assertExists()
        compose.onNodeWithText("Required findings").assertExists()
        compose.onNodeWithText("View B · Waiting").performScrollTo().performClick()
        compose.onNodeWithText("Depends on").assertExists()
        compose.onNodeWithText("View A · Review").assertExists()
    }

    @Test
    fun peerThreadLinksAcknowledgedReply() {
        val one = AgentTeamNote("question", "A", "B", "Tests?", timestamp, kind = "question")
        val two = AgentTeamNote("reply", "B", "A", "OK", timestamp, kind = "answer", replyTo = one.id, acknowledgedAt = timestamp)
        val other = one.copy(id = "other", text = "Unrelated", kind = "info")
        compose.setContent { GaiaTheme { MessageThreads(board.copy(notes = listOf(one, two, other)), links) } }
        compose.onNodeWithText("Answer (1)").performScrollTo().performClick()
        compose.onNodeWithText("Unrelated").assertDoesNotExist()
        compose.onNodeWithText("Thread · 2 messages").assertExists()
        compose.onNodeWithText("Question").assertExists()
        compose.onNodeWithText("Answer").assertExists()
        compose.onNodeWithText("B → A · Acknowledged").assertExists()
        compose.onNodeWithText("Reply to A · Tests?").assertExists()
    }
}
