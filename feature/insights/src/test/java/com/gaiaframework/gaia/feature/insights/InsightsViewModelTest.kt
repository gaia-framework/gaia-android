package com.gaiaframework.gaia.feature.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.domain.features.InsightRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationCoordinator
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationState
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightCatchUp
import com.gaiaframework.gaia.core.model.insights.InsightFeed
import com.gaiaframework.gaia.core.model.insights.InsightFeedback
import com.gaiaframework.gaia.core.model.insights.InsightPage
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightPreview
import com.gaiaframework.gaia.core.model.insights.InsightQuietOptions
import com.gaiaframework.gaia.core.model.insights.InsightQuietReport
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.InsightSettings
import com.gaiaframework.gaia.core.model.insights.InsightSource
import com.gaiaframework.gaia.core.model.insights.InsightStatus
import com.gaiaframework.gaia.core.model.insights.QuietDecision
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InsightsViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private val repository = mockk<InsightRepository>()
    private val events =
        mockk<UserEventRepository> {
            every { events } returns emptyFlow()
            every { connected } returns emptyFlow()
        }
    private val scope = InsightScope()
    private val item =
        Insight(
            id = "one",
            revision = 1,
            kind = "dependency",
            title = "A blocker merged",
            summary = "Release",
            why = "Review pending checks.",
            classification = "supported",
            state = "active",
            urgent = false,
            read = true,
            createdAt = "2026-12-13T16:00:00Z",
            verifiedAt = "2026-12-13T16:00:00Z",
            expiresAt = "2099-12-14T18:00:00Z",
            actions = listOf("draft"),
        )

    private val status = InsightStatus(true, false, true, null, false, true, item.verifiedAt)
    private val supported = status.copy(reviewEnabled = true)
    private val snapshot = InsightCatchUp(listOf(item), null, item.verifiedAt, "batch", 0)
    private val prefs =
        mockk<InsightPreferences> {
            every { revision } returns 1
            every { enabled } returns true
            every { paused } returns false
            every { shadow } returns null
        }

    private fun model(): InsightsViewModel {
        coEvery { repository.status() } returns status
        coEvery { repository.settings(status, any()) } returns InsightSettings(status, prefs, emptyList())
        coEvery { repository.list(any(), any(), any()) } returns InsightPage(listOf(item))
        coEvery { repository.detail(item.id) } returns item
        val push = mockk<PushRegistrationCoordinator> { every { state } returns MutableStateFlow(PushRegistrationState()) }
        return InsightsViewModel(repository, events, push, mockk())
    }

    private fun reviewModel(): InsightsViewModel {
        val model = model()
        coEvery { repository.status() } returns supported
        coEvery { repository.settings(supported, true) } returns InsightSettings(supported, prefs, emptyList())
        coEvery { repository.catchUp(scope) } returns snapshot
        return model
    }

    @Test fun withdrawalImmediatelyErasesEvidenceBeforeRefetch() =
        runTest(main.dispatcher) {
            val model = model()
            model.resume(InsightDestination(id = item.id))
            advanceUntilIdle()
            assertNotNull(model.state.value.detail)
            model.refreshVisible(accessChanged = true)
            assertNull(model.state.value.detail)
            assertNull(model.state.value.settings)
            assertEquals(emptyList<Insight>(), model.state.value.items)
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.detail(any()) }
        }

    @Test fun leavingSettingsOffersOnlyGrantedDestinationsAndTheirCombinations() {
        every { prefs.sources } returns listOf("project:red", "assistant:blue", "memory")
        val options =
            listOf(
                InsightSource("project:red", "Red", "project", ""),
                InsightSource("assistant:blue", "Blue", "assistant", ""),
                InsightSource("assistant:green", "Green", "assistant", ""),
                InsightSource("memory", "Memory", "memory", ""),
            )
        val state =
            InsightsUiState(
                scope = InsightScope(projectId = "red"),
                settingsOpen = true,
                settings = InsightSettings(status, prefs, options),
            ).closeTopLayer()
        assertEquals(2, state.settings?.sources?.size)
        val combined = InsightScope(projectId = "red", assistantId = "blue")
        assertTrue("Red · Blue" to combined in state.scopeChoices())
        assertEquals("Red · Blue", state.copy(scope = combined).scopeName)
    }

    @Test fun personalDeepLinkCannotMarkAnUnrelatedProjectItemRead() =
        runTest(main.dispatcher) {
            val model = model()
            coEvery { repository.detail(item.id) } returns item.copy(projectId = "red", read = false)
            model.resume(InsightDestination(id = item.id))
            advanceUntilIdle()
            assertNull(model.state.value.detail)
            assertEquals(scope, model.state.value.scope)
            assertNotNull(model.state.value.error)
            coVerify(exactly = 0) { repository.feedback(any(), any(), any()) }
        }

    @Test fun hiddenReviewDoesNotRequestUnadvertisedRoutes() =
        runTest(main.dispatcher) {
            val model = model()
            model.resume(InsightDestination())
            advanceUntilIdle()
            InsightReviewPage.entries.forEach { model.onAction(InsightsAction.ShowReview(it)) }
            advanceUntilIdle()
            assertNull(model.state.value.reviewPage)
            coVerify(exactly = 0) { repository.catchUp(any()) }
            coVerify(exactly = 0) { repository.quiet(any(), any()) }
        }

    @Test fun scopedAcknowledgementRequiresTheExactSnapshotAndNeverMarksAnItemRead() =
        runTest(main.dispatcher) {
            val model = reviewModel()
            val project = InsightScope(projectId = "red")
            val unread = item.copy(projectId = "red", read = false)
            val rows = snapshot.copy(items = listOf(unread), remaining = 1)
            coEvery { repository.catchUp(project) } returns rows
            coEvery { repository.acknowledge(project, "batch") } returns 1
            coEvery { repository.detail(item.id) } returns unread
            model.resume(InsightDestination(scope = project))
            advanceUntilIdle()
            model.onAction(InsightsAction.ShowReview(InsightReviewPage.Updates))
            advanceUntilIdle()
            model.onAction(InsightsAction.Open(item.id))
            advanceUntilIdle()
            assertEquals(unread, model.state.value.detail)
            model.resume(InsightDestination())
            advanceUntilIdle()
            model.onAction(InsightsAction.Back)
            model.onAction(InsightsAction.MarkReviewed("older"))
            advanceUntilIdle()
            coVerify(exactly = 0) { repository.acknowledge(any(), any()) }
            coEvery { repository.catchUp(project) } returns rows.copy(checkpoint = "next")
            model.onAction(InsightsAction.MarkReviewed("batch"))
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.acknowledge(project, "batch") }
            coVerify(exactly = 0) { repository.feedback(any(), any(), any()) }
            assertEquals(
                "next",
                model.state.value.updates
                    ?.checkpoint,
            )
        }

    @Test fun staleReviewRefetchesWithoutAcknowledgingAnotherBatch() =
        runTest(main.dispatcher) {
            val model = reviewModel()
            model.resume(InsightDestination())
            advanceUntilIdle()
            model.onAction(InsightsAction.ShowReview(InsightReviewPage.Updates))
            advanceUntilIdle()
            coEvery { repository.acknowledge(scope, "batch") } throws InsightFailure(InsightIssue.Conflict)
            coEvery { repository.catchUp(scope) } returns snapshot.copy(checkpoint = "changed")
            model.onAction(InsightsAction.MarkReviewed("batch"))
            advanceUntilIdle()
            assertEquals(
                "changed",
                model.state.value.updates
                    ?.checkpoint,
            )
            assertNotNull(model.state.value.error)
            coVerify(exactly = 1) { repository.acknowledge(any(), any()) }
        }

    @Test fun backingOutOfAnUnavailableReviewRestoresTheInbox() =
        runTest(main.dispatcher) {
            val model = reviewModel()
            coEvery { repository.catchUp(scope) } throws InsightFailure(InsightIssue.Unavailable)
            model.resume(InsightDestination())
            advanceUntilIdle()
            model.onAction(InsightsAction.ShowReview(InsightReviewPage.Updates))
            advanceUntilIdle()
            assertNull(model.state.value.settings)
            assertNotNull(model.state.value.error)
            model.onAction(InsightsAction.Back)
            advanceUntilIdle()
            assertEquals(listOf(item), model.state.value.items)
            assertNull(model.state.value.reviewPage)
        }

    @Test fun removedCapabilityClearsDetailAndUnreviewedSnapshot() =
        runTest(main.dispatcher) {
            val model = reviewModel()
            model.resume(InsightDestination())
            advanceUntilIdle()
            model.onAction(InsightsAction.ShowReview(InsightReviewPage.Updates))
            advanceUntilIdle()
            model.onAction(InsightsAction.Open(item.id))
            advanceUntilIdle()
            assertNotNull(model.state.value.detail)
            coEvery { repository.status() } returns status
            model.refreshVisible()
            advanceUntilIdle()
            assertNull(model.state.value.reviewPage)
            assertNull(model.state.value.detail)
            assertNull(model.state.value.updates)
        }

    @Test fun quietPreviewStaysReadOnlyEvenWhenOff() =
        runTest(main.dispatcher) {
            val model = reviewModel()
            every { prefs.enabled } returns false
            val assistant = InsightScope(assistantId = "blue")
            val proposed = InsightQuietOptions(dailyLimit = 0)
            val report = InsightQuietReport(item.verifiedAt, QuietDecision(0, emptyList()), null)
            coEvery { repository.quiet(assistant) } returns report
            coEvery { repository.quiet(assistant, proposed) } returns report.copy(preview = report.current)
            model.resume(InsightDestination(scope = assistant))
            advanceUntilIdle()
            model.onAction(InsightsAction.ShowReview(InsightReviewPage.Quiet))
            advanceUntilIdle()
            assertEquals(report, model.state.value.report)
            model.onAction(InsightsAction.Simulate(proposed))
            advanceUntilIdle()
            assertNotNull(
                model.state.value.report
                    ?.preview,
            )
            coVerify(exactly = 0) { repository.list(any(), any(), any()) }
            coVerify(exactly = 0) { repository.update(any(), any()) }
            coVerify(exactly = 0) { repository.refresh(any()) }
        }

    @Test fun readAcknowledgementDoesNotReplaceOfficialActionList() =
        runTest(main.dispatcher) {
            val model = model()
            val unread = item.copy(read = false)
            val read = item.copy(revision = 2, actions = listOf("draft", "create_watcher"))
            coEvery { repository.detail(item.id) } returnsMany listOf(unread, read)
            coEvery { repository.feedback(unread, InsightFeedback.Read) } returns item
            model.resume(InsightDestination(id = item.id))
            advanceUntilIdle()
            assertEquals(read, model.state.value.detail)
        }

    @Test fun eventDuringLoadRechecksPolicyAndClearsVisibleContent() =
        runTest(main.dispatcher) {
            val model = model()
            val disabled = status.copy(available = false)
            coEvery { repository.status() } returnsMany listOf(status, disabled)
            coEvery { repository.settings(disabled, any()) } returns InsightSettings(disabled, prefs, emptyList())
            model.resume(InsightDestination(id = item.id))
            model.refreshVisible()
            advanceUntilIdle()
            assertNull(model.state.value.detail)
            assertEquals(emptyList<Insight>(), model.state.value.items)
            val refreshed = requireNotNull(model.state.value.settings)
            assertEquals(disabled, refreshed.status)
            coVerify(exactly = 1) { repository.detail(any()) }
        }

    @Test fun rejectsCrossScopeItemsAndErasesPrivateContentOnError() =
        runTest(main.dispatcher) {
            val model = model()
            val project = InsightScope(projectId = "red")
            val assistant = InsightScope(assistantId = "blue")
            val rows = listOf(item, item.copy(projectId = "red", id = "two"), item.copy(assistantId = "blue", id = "three"))
            coEvery { repository.list(any(), any(), any()) } returns InsightPage(rows)
            model.resume(InsightDestination())
            advanceUntilIdle()
            assertEquals(
                "one",
                model.state.value.items
                    .single()
                    .id,
            )
            model.onAction(InsightsAction.SelectScope(project))
            advanceUntilIdle()
            assertEquals(
                "two",
                model.state.value.items
                    .single()
                    .id,
            )
            model.onAction(InsightsAction.SelectScope(assistant))
            advanceUntilIdle()
            assertEquals(
                "three",
                model.state.value.items
                    .single()
                    .id,
            )
            coEvery { repository.status() } throws InsightFailure(InsightIssue.Offline)
            model.refreshVisible()
            advanceUntilIdle()
            assertTrue(
                model.state.value.items
                    .isEmpty(),
            )
            assertNull(model.state.value.detail)
            assertNotNull(model.state.value.error)
        }

    @Test fun staleSettingsNeverOverwriteAChangeFromAnotherDevice() =
        runTest(main.dispatcher) {
            val model = model()
            model.resume(InsightDestination(settings = true))
            advanceUntilIdle()
            val old = mockk<InsightPreferences> { every { revision } returns 0 }
            model.onAction(InsightsAction.Save(old))
            advanceUntilIdle()
            coVerify(exactly = 0) { repository.update(any(), any()) }
            assertNotNull(model.state.value.error)
            assertEquals(prefs, requireNotNull(model.state.value.settings).preferences)
        }

    @Test fun refreshedDetailsRejectStaleFeedbackAndPreviews() =
        runTest(main.dispatcher) {
            val model = model()
            val stale =
                listOf(
                    InsightsAction.Respond("another", item.revision, InsightFeedback.Resolve),
                    InsightsAction.Preview(item.id, item.revision - 1, "draft"),
                    InsightsAction.Preview(item.id, item.revision, "create_watcher"),
                )
            stale.forEach { action ->
                model.resume(InsightDestination())
                advanceUntilIdle()
                model.onAction(InsightsAction.Open(item.id))
                advanceUntilIdle()
                model.onAction(action)
                advanceUntilIdle()
                assertNotNull(model.state.value.error)
            }
            coVerify(exactly = 0) { repository.feedback(any(), any(), any()) }
            coVerify(exactly = 0) { repository.preview(any(), any(), any()) }
        }

    @Test fun revalidatesPreviewAndRefusesAChangedDecision() =
        runTest(main.dispatcher) {
            val model = model()
            coEvery { repository.preview(item, "draft") } returns InsightPreview("preview", "Draft", "Review", item.expiresAt, true)
            model.resume(InsightDestination(id = item.id))
            advanceUntilIdle()
            model.onAction(InsightsAction.Preview(item.id, item.revision, "draft"))
            advanceUntilIdle()
            assertNotNull(model.state.value.preview)
            coEvery { repository.detail(item.id) } returns item.copy(revision = 2)
            model.onAction(InsightsAction.Confirm("preview"))
            advanceUntilIdle()
            assertNull(model.state.value.preview)
            assertNotNull(model.state.value.error)
            coVerify(exactly = 0) { repository.execute(any(), any()) }
        }

    @Test fun historyAndBriefingAreServerAuthoritativeAndRetainTheDestination() =
        runTest(main.dispatcher) {
            val model = model()
            model.resume(InsightDestination())
            advanceUntilIdle()
            model.onAction(InsightsAction.SelectFeed(InsightFeed.History))
            advanceUntilIdle()
            model.onAction(InsightsAction.SelectFeed(InsightFeed.Briefing))
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.list(scope, InsightFeed.History, null) }
            coVerify(exactly = 1) { repository.list(scope, InsightFeed.Briefing, null) }
            coVerify(exactly = 0) { repository.feedback(any(), any(), any()) }
        }
}
