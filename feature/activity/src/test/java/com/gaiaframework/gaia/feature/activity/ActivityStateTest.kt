package com.gaiaframework.gaia.feature.activity

import com.gaiaframework.gaia.core.model.activity.ActivityCounts
import com.gaiaframework.gaia.core.model.activity.ActivityHandoff
import com.gaiaframework.gaia.core.model.activity.ActivityItem
import com.gaiaframework.gaia.core.model.activity.ActivityPage
import com.gaiaframework.gaia.core.model.activity.Assignment
import com.gaiaframework.gaia.core.model.activity.AssignmentCommand
import com.gaiaframework.gaia.core.model.activity.AssignmentStep
import com.gaiaframework.gaia.core.model.activity.DelegatedPermission
import com.gaiaframework.gaia.core.model.activity.DelegationCapabilities
import com.gaiaframework.gaia.core.model.activity.gitHubSelection
import com.gaiaframework.gaia.core.model.insights.InsightScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ActivityStateTest {
    private val now = Instant.parse("2027-02-11T15:30:00Z")
    private val item = ActivityItem("a", "delegation", "a", "Review release", "review", "", now.toString(), 5, true)
    private val step = AssignmentStep("workflow release", "workflow", "pending", "No input", null, 4)
    private val assignment =
        Assignment(
            item,
            item.title,
            "review",
            now.plusSeconds(60).toString(),
            listOf(step),
            emptyList(),
            null,
            setOf(AssignmentCommand.Approve),
            false,
        )

    @Test
    fun patchShortcutStaysInScopeAndAlwaysRequiresReview() {
        val policy = DelegationCapabilities(true, "execute", true, 16, releases = true, releaseActions = listOf("apply-patch"))
        val id = "726271bd-161f-4024-b65c-4b08ae800000"
        val prepared = item.copy(status = "completed", projectId = "project", sourceId = id)
        val patch = step.copy(kind = "patch", label = "after 1: patch org/client SHA sdk@1.2.3", status = "verified", patch = "+sdk")
        val plan = assignment.copy(item = prepared, result = "Private diff", steps = listOf(step, patch))
        val draft = requireNotNull(plan.patchDraft(1, policy))
        assertEquals(DelegatedPermission.Review, draft.permission)
        assertEquals("project", draft.scope.projectId)
        assertEquals("apply-patch org/client $id 2 gaia/deps-726271bd-2", draft.checks)
        val source = requireNotNull(draft.linkedSource())
        assertEquals("draft-pr org/client gaia/deps-726271bd-2", source)
        assertTrue(validTarget(source, "develop"))
        assertFalse(validTarget(source, "gaia/deps-726271bd-2"))
        assertFalse(validTarget(source, "main\nother"))
        assertNull(draft.copy(checks = draft.checks + "\nother").linkedSource())
        assertNull(plan.patchDraft(1, policy.copy(frozen = true)))
        assertNull(plan.patchDraft(0, policy))
        assertNull(plan.copy(result = null).patchDraft(1, policy))
    }

    @Test
    fun releaseAuthorizationRequiresEveryChangeAndPatch() {
        val policy = DelegationCapabilities(true, "execute", true, 16, releases = true, releaseActions = listOf("merge", "apply-patch"))
        val merge = step.copy(kind = "merge", label = "merge org/repo#4")
        val patch = step.copy(kind = "apply-patch", label = "apply-patch org/repo", patch = "+ locked")
        val plan = assignment.copy(item = item.copy(status = "proposed"), permission = "release", steps = listOf(merge, patch))
        val state = ActivityState(assignment = plan, capabilities = policy)
        assertTrue(state.permits(AssignmentCommand.Authorize))
        assertFalse(state.copy(capabilities = policy.copy(releases = false)).permits(AssignmentCommand.Authorize))
        assertFalse(state.copy(capabilities = policy.copy(frozen = true)).permits(AssignmentCommand.Authorize))
        assertFalse(state.copy(capabilities = policy.copy(releaseActions = listOf("merge"))).permits(AssignmentCommand.Authorize))
        assertFalse(state.copy(assignment = plan.copy(steps = listOf(patch.copy(patch = null)))).permits(AssignmentCommand.Authorize))
        listOf("manual", "appointment", "remind", "workflow", "unknown").forEach {
            val invalid = plan.copy(steps = listOf(merge, step.copy(kind = it)))
            assertFalse(state.copy(assignment = invalid).permits(AssignmentCommand.Authorize))
        }
        val review = plan.copy(item = item)
        assertTrue(state.copy(assignment = review, capabilities = policy.copy(releases = false)).permits(AssignmentCommand.Approve))
        assertFalse(state.copy(assignment = review).permits(AssignmentCommand.Authorize))
    }

    @Test
    fun changedSnapshotInvalidatesReviewAndRetainsNoGrant() {
        val review = Review(assignment, AssignmentCommand.Approve, "request")
        val state = ActivityState(assignment = assignment, review = review)
        assertEquals(review, state.display(assignment, keepReview = true).review)
        val changed = assignment.copy(steps = listOf(step.copy(version = 5)))
        val updated = state.display(changed, keepReview = true)
        assertNull(updated.review)
        assertTrue(updated.notice.orEmpty().contains("changed"))
        assertFalse(state.canAct)
        assertFalse(assignment.replaceable)
        val paused = assignment.copy(item = item.copy(status = "paused"))
        assertTrue(paused.replaceable)
        val limited = paused.copy(item = paused.item.copy(changeLimit = 2, changesUsed = 2))
        assertEquals(0, limited.revised().copy(permission = DelegatedPermission.Review).proposalLimit)
        assertFalse(paused.copy(steps = listOf(step.copy(authorizedAt = now.toString()))).replaceable)
        assertEquals(DelegatedPermission.Track, paused.revised().permission)
        assertEquals(item.revision, paused.revised().replaces?.revision)
    }

    @Test
    fun disabledOrUnknownModeOffersNoWriteControls() {
        val capabilities = DelegationCapabilities(true, "observe", true, 16)
        assertEquals(listOf(DelegatedPermission.Track), capabilities.permissions)
        assertTrue(capabilities.copy(mode = "unrecognized").permissions.isEmpty())
        assertTrue(capabilities.copy(enabled = false).permissions.isEmpty())
        val execute = capabilities.copy(mode = "execute", workflows = true)
        assertTrue(execute.permissions.contains(DelegatedPermission.Review))
        val state = ActivityState(capabilities = execute, assignment = assignment)
        assertTrue(state.permits(AssignmentCommand.Approve))
        assertFalse(state.copy(capabilities = execute.copy(frozen = true)).permits(AssignmentCommand.Approve))
        assertTrue(state.copy(capabilities = execute.copy(frozen = true)).permits(AssignmentCommand.Stop))
        assertFalse(execute.canApprove("draft-pr"))
        assertFalse(execute.canApprove("unknown"))
    }

    @Test
    fun aSinglePrivateReminderRequiresExplicitConsentAndACompatibleServer() {
        val settings = DelegationCapabilities(true, "execute", true, 16, reminders = true)
        val available = settings.copy(selectedReminders = true)
        val remind = step.copy(kind = "remind")
        val preview = assignment.copy(permission = "selected", steps = listOf(remind), item = item.copy(status = "proposed"))
        val state = ActivityState(assignment = preview, capabilities = available)
        assertTrue(state.permits(AssignmentCommand.Authorize))
        assertFalse(state.copy(capabilities = settings).permits(AssignmentCommand.Authorize))
        assertFalse(state.copy(capabilities = available.copy(frozen = true)).permits(AssignmentCommand.Authorize))
        assertFalse(preview.copy(steps = listOf(step, remind)).personalReminder)
        assertFalse(preview.copy(steps = listOf(remind, remind)).personalReminder)
        assertFalse(preview.copy(item = preview.item.copy(projectId = "p")).personalReminder)
        assertTrue(preview.copy(steps = listOf(step.copy(kind = "wait"), remind)).personalReminder)
        val draft = Draft(InsightScope(), "Check reminder", "remind 2027-02-12T00:00:00Z Check", DelegatedPermission.Selected)
        assertNull(draft.validation(16))
        assertTrue(draft.copy(checks = "manual").validation(16) != null)
    }

    @Test
    fun appointmentStaysPersonalAndPrecedesTheReminder() {
        val label = "appointment ${"a".repeat(43)} 1 2027-02-12T15:30:00Z"
        val reminder = "remind 2027-02-12T14:00:00Z Prepare"
        val draft = Draft(InsightScope(), "Check appointment", reminder, DelegatedPermission.Selected)
        val selection = draft.withAppointment(label)
        assertEquals(listOf(label, reminder), selection.steps)
        assertEquals(selection, selection.withAppointment(label))
        assertNull(selection.validation(16))
        val other = draft.copy(scope = InsightScope(projectId = "project"))
        assertEquals(other, other.withAppointment(label))
    }

    @Test
    fun dependencyOrderSurvivesRevisionAndFeedbackUsesKnownCommands() {
        assertEquals("after none: workflow release", step.copy(dependsOn = emptyList()).line)
        val display = "after 1,2: workflow release"
        assertEquals(display, step.copy(dependsOn = listOf(1, 2)).line)
        assertEquals(display, step.copy(dependsOn = listOf(1, 2), label = display).line)
        val expected = setOf("wrong_result", "bad_timing", "wrong_context", "already_resolved")
        assertEquals(
            expected,
            AssignmentCommand.entries
                .filter { it.feedbackLabel != null }
                .map { it.wireName }
                .toSet(),
        )
    }

    @Test
    fun artifactProofCanPrecedeOneReminderWithoutAllowingAdditionalActions() {
        val artifact = step.copy(kind = "artifact", label = "artifact @fixture/sdk@2.0.0 sha512-" + "A".repeat(86) + "==")
        val remind = step.copy(kind = "remind")
        val preview = assignment.copy(permission = "selected", steps = listOf(artifact, remind), item = item.copy(status = "proposed"))
        val settings = DelegationCapabilities(true, "execute", true, 16, reminders = true, selectedReminders = true)
        val state = ActivityState(assignment = preview, capabilities = settings)
        assertTrue(state.permits(AssignmentCommand.Authorize))
        listOf("ready", "merged", "build", "sync", "dependency", "published", "patch").forEach { kind ->
            assertTrue(preview.copy(steps = listOf(artifact.copy(kind = kind), remind)).personalReminder)
        }
        assertFalse(preview.copy(steps = listOf(remind, artifact)).personalReminder)
        assertFalse(preview.copy(steps = listOf(artifact, step.copy(kind = "draft-pr"), remind)).personalReminder)
        assertFalse(preview.copy(steps = listOf(artifact, step.copy(kind = "unknown"), remind)).personalReminder)
        assertFalse(state.copy(capabilities = settings.copy(frozen = true)).permits(AssignmentCommand.Authorize))
    }

    @Test
    fun feedGroupsDecisionsFirstAndFiltersDestinationsExactly() {
        val rows =
            listOf(
                item.copy(id = "b", status = "paused", needsYou = false),
                item.copy(id = "c", status = "waiting", projectId = "p", needsYou = false),
                item.copy(id = "d", status = "new_status", needsYou = false),
                item,
            )
        val state = ActivityState(page = ActivityPage(rows, null, ActivityCounts(1, 4, now.toString()), emptyList()))
        assertEquals(listOf("Needs you", "Waiting", "Paused", "Other work"), state.groups().keys.toList())
        assertEquals(listOf(rows[1]), state.copy(filter = InsightScope("p")).visibleItems)
        assertTrue(state.copy(filter = InsightScope("p", "a")).visibleItems.isEmpty())
        assertNull(item.copy(source = "run", conversationId = "outside?danger").route)
        assertEquals("workflow-executions/a", item.copy(source = "workflow").route)
    }

    @Test
    fun gitHubSelectorsStripQuerySecretsAndRejectUnrelatedLinks() {
        val link = "https://github.com/org/repo/pull/23"
        assertEquals(link, gitHubSelection("$link?access=secret#comment"))
        assertNull(gitHubSelection("https://github.com@attacker.example/org/repo/pull/23"))
        assertNull(gitHubSelection("http://127.0.0.1/private"))
        assertNull(gitHubSelection("$link/files"))
        assertNull(gitHubSelection("https://github.com/org/../pull/23"))
        assertEquals("https://github.com/org/repo/releases/tag/v1", gitHubSelection("https://github.com/org/repo/releases/tag/v1/"))
    }

    @Test
    fun expiryAndPlanValidationFollowTheServerLimits() {
        val receipt = ActivityHandoff("sample", now.plusSeconds(60).toString())
        assertEquals(60L, receipt.secondsLeft(now))
        assertEquals(0L, receipt.secondsLeft(now.plusSeconds(60)))
        assertEquals(0L, ActivityHandoff("sample", "invalid").secondsLeft(now))
        val draft = Draft(InsightScope(), "Release", "check", days = 7)
        assertNull(draft.validation(1))
        assertEquals(now.plusSeconds(7 * 86400).toString(), draft.toDraft(now).expiresAt)
        assertTrue(draft.copy(checks = "one\ntwo").validation(1) != null)
        assertTrue(draft.copy(checks = "one\n one ").validation(4) != null)
        assertNull(draft.copy(checks = "a".repeat(512)).validation(4))
        assertTrue(draft.copy(checks = "a".repeat(513)).validation(4) != null)
    }
}
