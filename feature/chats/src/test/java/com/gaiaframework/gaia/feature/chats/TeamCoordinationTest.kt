package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.TeamPresetState
import com.gaiaframework.gaia.core.model.AgentTeam
import com.gaiaframework.gaia.core.model.AgentTeamAttempt
import com.gaiaframework.gaia.core.model.AgentTeamCatalog
import com.gaiaframework.gaia.core.model.AgentTeamFinding
import com.gaiaframework.gaia.core.model.AgentTeamLimits
import com.gaiaframework.gaia.core.model.AgentTeamNote
import com.gaiaframework.gaia.core.model.AgentTeamPreset
import com.gaiaframework.gaia.core.model.AgentTeamRole
import com.gaiaframework.gaia.core.model.AgentTeamTask
import com.gaiaframework.gaia.core.model.TeamChoice
import com.gaiaframework.gaia.core.ui.TeamRequirements
import com.gaiaframework.gaia.core.ui.TeamResultField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamCoordinationTest {
    private val source =
        AgentTeamTask(
            "source",
            "author",
            "Run checks",
            "Publish a report",
            emptyList(),
            3L,
            "review",
            requiredFindings = listOf("tests"),
            requiredArtifacts = listOf("report"),
            resources = listOf("build"),
            maxAttempts = 2,
            expectedResult = "Test count",
        )
    private val review = source.copy(key = "review", role = "qa", dependsOn = listOf("source"), independentReview = true)
    private val board =
        AgentTeam(
            "root",
            "Release",
            5L,
            "active",
            listOf(AgentTeamRole("qa", "Reviewer"), AgentTeamRole("author", "Author")),
            listOf(review, source),
            1L,
            limits = AgentTeamLimits(8, 10, 3, true, 8),
            strategy = "hybrid",
            strictRoles = true,
        )

    @Test
    fun resultSchemaAndCallLimitsSurviveEdits() {
        val fields = listOf(TeamResultField("count", "integer"), TeamResultField("label", "string", false))
        val requirements = TeamRequirements(requests = "12", fields = fields, expectedResult = "Ignore when structured")
        val change = board.draft(review).copy(requirements = requirements).change(board, review)
        val schema = checkNotNull(change.task.resultSchema)
        assertEquals(listOf("count"), schema.required)
        assertEquals("string", schema.properties["label"]?.type)
        assertEquals(null, change.task.expectedResult)
        assertEquals(12, change.task.maxRequests)
        val edited = board.draft(review.copy(resultSchema = schema, maxRequests = 12, expectedResult = null))
        assertEquals(fields, edited.requirements.fields)
        assertEquals("12", edited.requirements.requests)
        assertFalse(requirements.copy(fields = fields + fields.first()).valid(2))
        assertFalse(requirements.copy(fields = listOf(TeamResultField("prototype"))).valid(2))
        assertFalse(requirements.copy(requests = "1001").valid(2))
        assertFalse(requirements.copy(requests = "0").valid(2))
    }

    @Test
    fun sharedReadKeysAreDistinctFromExclusiveKeysAndSurviveEdits() {
        val original = review.copy(readResources = listOf("source", "docs"))
        val draft = board.draft(original)
        val updated = draft.change(board, original).task
        assertEquals(original.readResources, updated.readResources)
        assertEquals(original.resources, updated.resources)
        assertTrue(draft.validFor(board))
        assertFalse(draft.requirements.copy(readResources = "source, build").valid(2))
        assertFalse(draft.requirements.copy(readResources = "source, source").valid(2))
        assertTrue(draft.requirements.copy(readResources = (1..8).joinToString { "read$it" }).valid(2))
        assertFalse(draft.requirements.copy(readResources = (1..9).joinToString { "read$it" }).valid(2))
    }

    @Test
    fun versionTwoKeepsExistingFeaturesAndVersionOneOmitsProjectControls() {
        val legacy = AgentTeamCatalog(true)
        assertFalse(legacy.supportsCoordination)
        val v1 = legacy.copy(coordinationVersion = 1)
        assertTrue(v1.supportsCoordination)
        assertFalse(v1.supportsProjectCoordination)
        val v2 = legacy.copy(coordinationVersion = 2)
        assertTrue(v2.supportsCoordination)
        assertTrue(v2.supportsProjectCoordination)
    }

    @Test
    fun projectTeamsAreSelectedOnlyInTheirProject() {
        val preset = AgentTeamPreset("review", "Review", board.roles, 1, projectId = "one")
        val state = TeamPresetState(AgentTeamCatalog(true, presets = listOf(preset)))
        val choice = TeamChoice(preset.id)
        assertTrue(state.permits(choice, "one"))
        assertFalse(state.permits(choice, "two"))
        assertFalse(state.permits(choice))
    }

    @Test
    fun evidenceIsNamedAndCannotBeBlank() {
        val report = AgentTeamFinding("tests", "All passed", artifactKeys = listOf("report"))
        assertFalse(source.hasEvidence(emptyList()))
        assertFalse(source.hasEvidence(listOf(report.copy(text = " "))))
        assertFalse(source.hasEvidence(listOf(report.copy(artifactKeys = emptyList()))))
        assertFalse(source.hasEvidence(listOf(report.copy(key = "summary"))))
        assertTrue(source.hasEvidence(listOf(report)))
    }

    @Test
    fun planPrioritizesActionAndDoesNotLoseTheJumpTarget() {
        val urgent = review.copy(key = "blocked", state = "blocked")
        val groups = board.copy(tasks = board.tasks + urgent).planGroups()
        assertEquals(urgent, groups.first().single())
        assertEquals(2, groups.dependencyPositions().getValue("blocked"))
        assertEquals(listOf("blocked", "review", "source"), groups.flatten().map { it.key })
    }

    @Test
    fun timingAndRoleHistoryUseTheOriginalWorker() {
        val attempt = AgentTeamAttempt(1, "worker", "child", "completed", role = "qa", admittedAt = 10, completedAt = 75_010)
        assertEquals("1 min 15 s", attempt.elapsedLabel())
        assertEquals(null, attempt.copy(completedAt = null).elapsedLabel())
        assertEquals(null, attempt.copy(completedAt = 8).elapsedLabel())
        val updated = source.copy(role = "author", attempts = listOf(attempt))
        assertEquals(listOf("source · Reviewer"), board.copy(tasks = listOf(updated)).workerAssignments("worker"))
    }

    @Test
    fun dependencyMapOrdersTasksAndStopsAtCycles() {
        assertEquals(listOf(listOf(source), listOf(review)), board.levels())
        assertEquals(mapOf("source" to 2, "review" to 4), board.levels().dependencyPositions())
        val bad = board.copy(tasks = listOf(review, source.copy(dependsOn = listOf("review"))))
        assertEquals(1, bad.levels().size)
    }

    @Test
    fun editsPreserveRulesAndHonorRoleRestrictions() {
        val draft = board.draft(review)
        assertTrue(draft.validFor(board))
        assertFalse(draft.copy(role = "author").validFor(board))
        assertFalse(board.draft(source).copy(role = "qa").validFor(board))
        assertFalse(board.draft(null).fresh)
        val edit = draft.change(board, review)
        assertEquals(review.requiredFindings, edit.task.requiredFindings)
        assertEquals(review.requiredArtifacts, edit.task.requiredArtifacts)
        assertEquals(review.resources, edit.task.resources)
        assertEquals(review.maxAttempts, edit.task.maxAttempts)
        assertEquals(review.expectedResult, edit.task.expectedResult)
        assertTrue(edit.task.independentReview)
        assertFalse(TeamRequirements(resources = "a, a").valid(2))
        assertFalse(TeamRequirements(artifacts = "1bad").valid(2))
        assertFalse(TeamRequirements(attempts = "3").valid(2))
    }

    @Test
    fun receiptAndRoleReferToTheOriginalAttemptWhenWorkerChanges() {
        val old = AgentTeamAttempt(1, "test", "old", "completed", role = "qa")
        val revised = source.copy(role = "author")
        val note = AgentTeamNote("q", "source", "review", "Which record?", "now", recipientRunId = old.childRunId)
        assertEquals("Reviewer", board.attemptRole(revised, old))
        assertEquals("Author", board.attemptRole(revised, null))
        assertEquals("Not retrieved", note.deliveryLabel(board, old))
        assertEquals("Retrieved", note.copy(deliveredAt = "now").deliveryLabel(board, old))
        assertEquals("Acknowledged", note.copy(deliveredAt = "now", acknowledgedAt = "later").deliveryLabel(board, old))
    }

    @Test
    fun threadsGroupRepliesWithoutAssumingChronologicalOrder() {
        val first = AgentTeamNote("q", "qa", "author", "Source?", "now", kind = "question")
        val answer = first.copy(id = "a", kind = "answer", replyTo = "q", acknowledgedAt = "now")
        assertEquals(listOf(first, answer), listOf(answer, first).threads()["q"])
        assertEquals("Information", first.copy(kind = "info").kindLabel())
        assertEquals("Assistance request", first.copy(kind = "assistance").kindLabel())
        assertEquals("Review request", first.copy(kind = "review").kindLabel())
        assertEquals("Retrieval unknown", first.deliveryLabel(board, null))
        assertEquals("Retrieved", first.copy(deliveredAt = "later").deliveryLabel(board, null))
        assertEquals("Acknowledged", answer.deliveryLabel(board, null))
        assertEquals(1, listOf(first.copy(replyTo = "q")).threads().size)
    }
}
