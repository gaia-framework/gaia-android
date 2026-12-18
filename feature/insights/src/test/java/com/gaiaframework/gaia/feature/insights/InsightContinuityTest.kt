package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationCoordinator
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationState
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.FitStatus
import com.gaiaframework.gaia.core.model.insights.GoalStep
import com.gaiaframework.gaia.core.model.insights.InsightContinuity
import com.gaiaframework.gaia.core.model.insights.InsightFeed
import com.gaiaframework.gaia.core.model.insights.InsightGoal
import com.gaiaframework.gaia.core.model.insights.InsightGroup
import com.gaiaframework.gaia.core.model.insights.InsightPage
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import com.gaiaframework.gaia.core.model.insights.InsightSituation
import com.gaiaframework.gaia.core.model.insights.InsightStatus
import com.gaiaframework.gaia.core.model.insights.LinkDecision
import com.gaiaframework.gaia.core.model.insights.PlanningQuery
import com.gaiaframework.gaia.core.model.insights.PlanningReview
import com.gaiaframework.gaia.core.model.insights.SituationLink
import com.gaiaframework.gaia.core.model.insights.SituationRelationship
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InsightContinuityTest {
    @Test fun unavailableComparisonKeepsOnlyTheCurrentFormUntilEdited() =
        runTest(main.dispatcher) {
            val vm = model()
            coEvery { repo.continuity(workspace) } returns original.copy(contextualPlanning = true)
            coEvery { repo.evaluate(any(), any(), any()) } throws InsightFailure(InsightIssue.Rejected)
            vm.resume(InsightDestination(scope = workspace))
            advanceUntilIdle()
            vm.onAction(open)
            advanceUntilIdle()
            val form = vm.state.value.beginPlan(null)
            vm.onAction(InsightsAction.Plan(form))
            vm.onAction(InsightsAction.Evaluate(form))
            advanceUntilIdle()
            assertEquals(form, vm.state.value.planningForm)
            assertNotNull(vm.state.value.planningError)
            vm.onAction(InsightsAction.Plan(form.copy(minutes = "12")))
            assertNull(vm.state.value.planningError)
            vm.onAction(InsightsAction.Plan(form.copy(focusGoalId = "other")))
            assertNull(vm.state.value.planningForm)
        }

    @get:Rule val main = MainDispatcherRule()
    private val repo = mockk<InsightRepository>()
    private val status = InsightStatus(true, false, true, null, false, true, "now", continuityEnabled = true)
    private val prefs =
        InsightPreferences(
            1,
            true,
            false,
            "balanced",
            listOf("commitment"),
            listOf("identity", "learned"),
            "UTC",
            "21:00",
            "07:00",
            3,
            voice = false,
            personalize = true,
            model = false,
            investigate = true,
            toast = false,
            push = false,
            reflectOnFeedback = true,
        )
    private val workspace = InsightScope("project", "assistant")
    private val summary = InsightGroup("Pending", "Review", listOf("i1"), true)
    private val original = InsightContinuity(3, false, true, false, false, emptyList(), emptyList(), listOf(summary), listOf("Prior"))
    private val open = InsightsAction.ShowReview(InsightReviewPage.Goals)

    @Test fun onlyCurrentSituationChoicesAreAllowed() {
        val choices =
            mapOf(
                SituationRelationship.Confirmed to setOf(LinkDecision.Exclude),
                SituationRelationship.Verified to setOf(LinkDecision.Exclude),
                SituationRelationship.Available to setOf(LinkDecision.Confirm),
                SituationRelationship.Excluded to setOf(LinkDecision.Restore),
                SituationRelationship.Suggested to setOf(LinkDecision.Confirm, LinkDecision.Exclude),
            )
        for ((relationship, permitted) in choices) {
            val link = SituationLink("i", "Build", "Source", relationship)
            val situation = InsightSituation("g", "Goal", "Pending", "now", listOf(link), emptyList())
            val page = original.copy(situations = listOf(situation))
            for (decision in LinkDecision.entries) {
                val change = ContinuityChange.Link("g", "i", decision)
                assertEquals(decision in permitted, page.allows(change))
                assertFalse(original.allows(change))
                assertFalse(page.allows(change.copy(id = "other")))
                assertFalse(page.allows(change.copy(itemId = "another")))
            }
        }
    }

    @Test fun planningRequiresExplicitEvaluationAndDropsStaleResultsWhileRetainingSelectionsOnRotation() =
        runTest(main.dispatcher) {
            val vm = model()
            val supported = original.copy(contextualPlanning = true)
            coEvery { repo.continuity(workspace) } returns supported
            vm.resume(InsightDestination(scope = workspace))
            advanceUntilIdle()
            vm.onAction(open)
            advanceUntilIdle()
            val form =
                vm.state.value
                    .beginPlan(null)
                    .copy(minutes = "41")
            vm.onAction(InsightsAction.Plan(form))
            vm.resume(InsightDestination(scope = workspace))
            advanceUntilIdle()
            assertEquals(form, vm.state.value.planningForm)
            coVerify(exactly = 0) { repo.evaluate(any(), any(), any()) }
            val result = PlanningReview.Next(3, "now", emptyList(), 30, FitStatus.NoFit, null)
            coEvery { repo.evaluate(workspace, 3, PlanningQuery.Available(41)) } returns result
            vm.onAction(InsightsAction.Evaluate(form))
            advanceUntilIdle()
            assertEquals(result, vm.state.value.planningReview)
            coEvery { repo.continuity(workspace) } returns supported.copy(revision = 4)
            vm.refreshVisible()
            advanceUntilIdle()
            assertNull(vm.state.value.planningReview)
            assertNull(vm.state.value.planningForm)
            vm.onAction(InsightsAction.Evaluate(form))
            advanceUntilIdle()
            coVerify(exactly = 1) { repo.evaluate(any(), any(), any()) }
        }

    @Test fun refreshedMilestoneProofInvalidatesPendingComparisonsEvenAtTheSameRevision() =
        runTest(main.dispatcher) {
            val vm = model()
            val tracker = GoalStep("pr river/app#42")
            val manual = GoalStep("Review release notes")
            val goal = InsightGoal("g", "Ship", "active", listOf(tracker, manual), emptyList())
            val initial = original.copy(contextualPlanning = true, goals = listOf(goal))
            coEvery { repo.continuity(workspace) } returns initial
            vm.resume(InsightDestination(scope = workspace))
            advanceUntilIdle()
            vm.onAction(open)
            advanceUntilIdle()
            val dependency =
                vm.state.value
                    .beginPlan(goal.id)
                    .copy(scenario = ScenarioChoice.Dependency)
            val effort = dependency.copy(scenario = ScenarioChoice.Effort, step = 1)
            vm.onAction(InsightsAction.Plan(dependency))
            assertEquals(dependency, vm.state.value.planningForm)
            val automaticOnly = goal.copy(steps = listOf(tracker, manual.copy(done = true)))
            assertFalse(dependency.validFor(vm.state.value.copy(continuity = initial.copy(goals = listOf(automaticOnly)))))
            val completed = goal.copy(steps = listOf(tracker.copy(done = true), manual))
            coEvery { repo.continuity(workspace) } returns initial.copy(goals = listOf(completed))
            vm.refreshVisible()
            advanceUntilIdle()
            assertNull(vm.state.value.planningForm)
            for (outdated in listOf(dependency, effort)) {
                vm.onAction(InsightsAction.Plan(outdated))
                vm.onAction(InsightsAction.Evaluate(outdated))
                advanceUntilIdle()
                assertNull(vm.state.value.planningForm)
            }
            coVerify(exactly = 0) { repo.evaluate(any(), any(), any()) }
            assertTrue(effort.copy(step = 2).validFor(vm.state.value))
        }

    private fun model(): InsightsViewModel {
        val events =
            mockk<UserEventRepository> {
                every { events } returns emptyFlow()
                every { connected } returns emptyFlow()
            }
        val push = mockk<PushRegistrationCoordinator> { every { state } returns MutableStateFlow(PushRegistrationState()) }
        coEvery { repo.status() } returns status
        coEvery { repo.settings(any(), any()) } answers { InsightSettings(firstArg(), prefs, emptyList()) }
        coEvery { repo.list(any(), any(), any()) } returns InsightPage(emptyList())
        coEvery { repo.continuity(workspace) } returns original
        return InsightsViewModel(repo, events, push, mockk())
    }

    @Test fun pausedAndCompletedGoalsOnlyHideProgressWhenProofIsUnavailable() {
        val manual = InsightGoal("g", "Ship", "active", listOf(GoalStep("Check release notes", true)), emptyList())
        val tracked = manual.copy(steps = manual.steps + GoalStep("pr owner/app#42"))
        assertFalse(tracked.automaticChecksStopped)
        listOf("paused", "completed").forEach { state ->
            assertFalse(manual.copy(state = state).automaticChecksStopped)
            assertTrue(tracked.copy(state = state).automaticChecksStopped)
        }
    }

    @Test fun conflictingEditRefetchesTheRightScopeAndDoesNotReplay() =
        runTest(main.dispatcher) {
            val model = model()
            model.resume(InsightDestination(scope = workspace))
            advanceUntilIdle()
            model.onAction(open)
            advanceUntilIdle()
            assertEquals(original, model.state.value.continuity)
            val change = ContinuityChange.Settings(rememberFeedback = true)
            val newer = original.copy(revision = 4, reflections = listOf("Current"))
            coEvery { repo.changeContinuity(workspace, 3, change) } throws InsightFailure(InsightIssue.Conflict)
            coEvery { repo.continuity(workspace) } returns newer
            model.onAction(InsightsAction.ChangeContinuity(workspace, 3, change))
            advanceUntilIdle()
            assertEquals(newer, model.state.value.continuity)
            assertNotNull(model.state.value.error)
            model.onAction(InsightsAction.ChangeContinuity(InsightScope(), 4, change))
            advanceUntilIdle()
            coVerify(exactly = 1) { repo.changeContinuity(any(), any(), any()) }
            model.onAction(InsightsAction.Back)
            advanceUntilIdle()
            assertEquals(workspace, model.state.value.scope)
            assertNull(model.state.value.continuity)
        }

    @Test fun usesReturnedRevisionAndErasesWithdrawnGroupsAndFeedback() =
        runTest(main.dispatcher) {
            val model = model()
            val change = ContinuityChange.Reset()
            coEvery { repo.changeContinuity(workspace, 3, change) } returns original.copy(revision = 9)
            model.resume(InsightDestination(scope = workspace))
            advanceUntilIdle()
            model.onAction(InsightsAction.SelectFeed(InsightFeed.Briefing))
            advanceUntilIdle()
            assertEquals(listOf(summary), model.state.value.briefingGroups)
            model.onAction(open)
            advanceUntilIdle()
            model.onAction(InsightsAction.ChangeContinuity(workspace, 3, change))
            advanceUntilIdle()
            assertEquals(
                9L,
                model.state.value.continuity
                    ?.revision,
            )
            coEvery { repo.status() } returns status.copy(continuityEnabled = false)
            model.refreshVisible(accessChanged = true)
            assertNull(model.state.value.continuity)
            advanceUntilIdle()
            assertTrue(
                model.state.value.briefingGroups
                    .isEmpty(),
            )
            assertNull(model.state.value.reviewPage)
            model.onAction(open)
            assertNull(model.state.value.reviewPage)
            coVerify(exactly = 2) { repo.continuity(workspace) }
        }

    @Test fun pausedAndShadowedDestinationsStayPrivateAndReviewRequiresAllGrants() {
        val state = InsightsUiState(settings = InsightSettings(status, prefs, emptyList()))
        assertTrue(state.canShow(InsightReviewPage.Goals))
        assertFalse(state.copy(settings = InsightSettings(status.copy(shadow = true), prefs, emptyList())).canShow(InsightReviewPage.Goals))
        assertFalse(state.copy(settings = InsightSettings(status, prefs.copy(paused = true), emptyList())).canShow(InsightReviewPage.Goals))
        assertTrue(prefs.allowsBehaviorReview)
        assertFalse(prefs.copy(sources = listOf("identity")).allowsBehaviorReview)
        assertFalse(prefs.copy(sources = listOf("learned")).allowsBehaviorReview)
        assertFalse(prefs.copy(personalize = false).allowsBehaviorReview)
        assertFalse(prefs.copy(reflectOnFeedback = false).allowsBehaviorReview)
    }
}
