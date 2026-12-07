package com.gaiaframework.gaia.feature.notifications

import com.gaiaframework.gaia.core.domain.features.NotificationRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationCoordinator
import com.gaiaframework.gaia.core.model.NotificationChannelPreference
import com.gaiaframework.gaia.core.model.NotificationItem
import com.gaiaframework.gaia.core.model.NotificationPreferences
import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<NotificationRepository>()
    private val userEvents = mockk<UserEventRepository>()
    private val pushRegistration = mockk<PushRegistrationCoordinator>(relaxed = true)

    @Test fun workflowChannelUsesToastByDefaultAndPreservesOwnerChoices() {
        val defaults = NotificationPreferences(emptyMap()).channel(NotificationPreferences.WORKFLOWS)
        assertEquals(NotificationChannelPreference(toast = true, push = false), defaults)
        val optedIn = NotificationPreferences(mapOf(NotificationPreferences.WORKFLOWS to NotificationChannelPreference(false, true)))
        assertEquals(NotificationChannelPreference(false, true), optedIn.channel(NotificationPreferences.WORKFLOWS))
    }

    @Test
    fun `archive switch replaces items and clears selection`() =
        runTest(mainDispatcherRule.dispatcher) {
            val inbox = notification("inbox", archived = false)
            val archived = notification("archived", archived = true)
            every { userEvents.events } returns MutableSharedFlow()
            coEvery { repository.notifications(false) } returns listOf(inbox)
            coEvery { repository.notifications(true) } returns listOf(archived)
            val viewModel = NotificationsViewModel(repository, userEvents, pushRegistration)
            advanceUntilIdle()

            viewModel.onAction(NotificationsAction.ToggleSelected("inbox"))
            viewModel.onAction(NotificationsAction.ShowArchive(true))
            advanceUntilIdle()

            assertTrue(viewModel.state.value.archived)
            assertEquals(listOf(archived), viewModel.state.value.items)
            assertTrue(
                viewModel.state.value.selectedIds
                    .isEmpty(),
            )
        }

    @Test
    fun `selected archive mutation applies every selected id and reloads`() =
        runTest(mainDispatcherRule.dispatcher) {
            val first = notification("one", archived = false)
            val second = notification("two", archived = false)
            every { userEvents.events } returns MutableSharedFlow()
            coEvery { repository.notifications(false) } returnsMany listOf(listOf(first, second), emptyList())
            coEvery { repository.archive(any()) } returns Unit
            val viewModel = NotificationsViewModel(repository, userEvents, pushRegistration)
            advanceUntilIdle()

            viewModel.onAction(NotificationsAction.ToggleSelected("one"))
            viewModel.onAction(NotificationsAction.ToggleSelected("two"))
            viewModel.onAction(NotificationsAction.ArchiveSelected)
            advanceUntilIdle()

            coVerify(exactly = 1) { repository.archive("one") }
            coVerify(exactly = 1) { repository.archive("two") }
            assertTrue(
                viewModel.state.value.items
                    .isEmpty(),
            )
            assertFalse(viewModel.state.value.busy)
        }

    @Test
    fun `saved push preference reconciles the device endpoint`() =
        runTest(mainDispatcherRule.dispatcher) {
            val initial =
                NotificationPreferences(
                    mapOf("conversation" to NotificationChannelPreference(toast = true, push = false)),
                )
            val updated =
                NotificationPreferences(
                    mapOf("conversation" to NotificationChannelPreference(toast = true, push = true)),
                )
            every { userEvents.events } returns MutableSharedFlow()
            coEvery { repository.notifications(false) } returns emptyList()
            coEvery { repository.preferences() } returns initial
            coEvery { repository.updatePreferences(updated) } returns updated
            val viewModel = NotificationsViewModel(repository, userEvents, pushRegistration)
            advanceUntilIdle()

            viewModel.onAction(NotificationsAction.OpenPreferences)
            advanceUntilIdle()
            viewModel.onAction(NotificationsAction.TogglePreference("conversation", "push"))
            viewModel.onAction(NotificationsAction.SavePreferences)
            viewModel.onAction(NotificationsAction.SavePreferences)
            advanceUntilIdle()

            coVerify(exactly = 1) { repository.updatePreferences(updated) }
            coVerify(exactly = 1) { pushRegistration.sync() }
            assertEquals(updated, viewModel.state.value.preferences)
            assertFalse(viewModel.state.value.preferencesOpen)
        }

    @Test
    fun `refresh retains rows selection and exposes failure until retry succeeds`() =
        runTest(mainDispatcherRule.dispatcher) {
            val item = notification("one", false)
            val vm = start(listOf(item))
            advanceUntilIdle()
            vm.onAction(NotificationsAction.ToggleSelected(item.id))
            val refresh = CompletableDeferred<List<NotificationItem>>()
            coEvery { repository.notifications(false) } coAnswers { refresh.await() }
            vm.onAction(NotificationsAction.Refresh)
            runCurrent()
            assertTrue(vm.state.value.loading)
            assertEquals(listOf(item), vm.state.value.items)
            assertEquals(setOf(item.id), vm.state.value.selectedIds)
            refresh.completeExceptionally(IllegalStateException("offline"))
            advanceUntilIdle()
            assertFalse(vm.state.value.loading)
            assertTrue(vm.state.value.error != null)
            assertEquals(listOf(item), vm.state.value.items)
            coEvery { repository.notifications(false) } returns listOf(item.copy(read = true))
            vm.onAction(NotificationsAction.Refresh)
            advanceUntilIdle()
            assertEquals(null, vm.state.value.error)
            assertTrue(
                vm.state.value.items
                    .single()
                    .read,
            )
            assertEquals(setOf(item.id), vm.state.value.selectedIds)
        }

    @Test
    fun `late inbox response cannot replace archive`() =
        runTest(mainDispatcherRule.dispatcher) {
            val response = CompletableDeferred<List<NotificationItem>>()
            every { userEvents.events } returns MutableSharedFlow()
            coEvery { repository.notifications(false) } coAnswers { withContext(NonCancellable) { response.await() } }
            val archived = notification("archived", true)
            coEvery { repository.notifications(true) } returns listOf(archived)
            val vm = NotificationsViewModel(repository, userEvents, pushRegistration)
            runCurrent()
            vm.onAction(NotificationsAction.ShowArchive(true))
            runCurrent()
            response.complete(listOf(notification("stale", false)))
            advanceUntilIdle()
            assertEquals(listOf(archived), vm.state.value.items)
            assertTrue(vm.state.value.archived)
            assertFalse(vm.state.value.loading)
        }

    @Test
    fun `rapid read taps claim one write and keep pending state until completion`() =
        runTest(mainDispatcherRule.dispatcher) {
            val item = notification("one", false)
            val vm = start(listOf(item))
            advanceUntilIdle()
            val write = CompletableDeferred<Unit>()
            coEvery { repository.setRead(item.id, true) } coAnswers { write.await() }
            coEvery { repository.notifications(false) } returns listOf(item.copy(read = true))
            vm.onAction(NotificationsAction.SetRead(item.id, true))
            vm.onAction(NotificationsAction.SetRead(item.id, true))
            vm.onAction(NotificationsAction.MarkAllRead)
            vm.onAction(NotificationsAction.ShowArchive(true))
            runCurrent()
            assertTrue(vm.state.value.busy)
            assertFalse(vm.state.value.archived)
            coVerify(exactly = 1) { repository.setRead(item.id, true) }
            coVerify(exactly = 0) { repository.markAllRead() }
            write.complete(Unit)
            advanceUntilIdle()
            assertFalse(vm.state.value.busy)
            assertTrue(
                vm.state.value.items
                    .single()
                    .read,
            )
            val feedback = vm.state.value.feedback!!
            assertEquals(NotificationResult.READ, feedback.result)
            vm.onAction(NotificationsAction.FeedbackShown(feedback.id - 1))
            assertEquals(feedback, vm.state.value.feedback)
            vm.onAction(NotificationsAction.FeedbackShown(feedback.id))
            assertEquals(null, vm.state.value.feedback)
        }

    @Test
    fun `partial archive failure reconciles completed ids without retrying writes`() =
        runTest(mainDispatcherRule.dispatcher) {
            val first = notification("one", false)
            val second = notification("two", false)
            val vm = start(listOf(first, second))
            advanceUntilIdle()
            coEvery { repository.archive("one") } returns Unit
            coEvery { repository.archive("two") } throws IllegalStateException("offline")
            coEvery { repository.notifications(false) } returns listOf(second)
            vm.onAction(NotificationsAction.ToggleSelected("one"))
            vm.onAction(NotificationsAction.ToggleSelected("two"))
            vm.onAction(NotificationsAction.ArchiveSelected)
            vm.onAction(NotificationsAction.ArchiveSelected)
            advanceUntilIdle()
            assertEquals(listOf(second), vm.state.value.items)
            assertEquals(setOf("two"), vm.state.value.selectedIds)
            assertEquals(
                NotificationResult.FAILED,
                vm.state.value.feedback
                    ?.result,
            )
            assertFalse(vm.state.value.busy)
            coVerify(exactly = 1) { repository.archive("one") }
            coVerify(exactly = 1) { repository.archive("two") }
        }

    @Test
    fun `selection mode can start empty and exit without marking anything read`() =
        runTest(mainDispatcherRule.dispatcher) {
            val vm = start(listOf(notification("one", false)))
            advanceUntilIdle()
            vm.onAction(NotificationsAction.StartSelection)
            assertTrue(vm.state.value.selecting)
            assertTrue(
                vm.state.value.selectedIds
                    .isEmpty(),
            )
            vm.onAction(NotificationsAction.ToggleSelected("one"))
            vm.onAction(NotificationsAction.Refresh)
            advanceUntilIdle()
            assertTrue(vm.state.value.selecting)
            assertEquals(setOf("one"), vm.state.value.selectedIds)
            vm.onAction(NotificationsAction.ClearSelection)
            assertFalse(vm.state.value.selecting)
            coVerify(exactly = 0) { repository.setRead(any(), any()) }
        }

    @Test
    fun `events during preference loading wait for the pending operation then refresh`() =
        runTest(mainDispatcherRule.dispatcher) {
            val events = MutableSharedFlow<UserEvent>()
            every { userEvents.events } returns events
            val item = notification("one", false)
            coEvery { repository.notifications(false) } returns listOf(item)
            val preferences = CompletableDeferred<NotificationPreferences>()
            coEvery { repository.preferences() } coAnswers { preferences.await() }
            val vm = NotificationsViewModel(repository, userEvents, pushRegistration)
            advanceUntilIdle()
            vm.onAction(NotificationsAction.OpenPreferences)
            runCurrent()
            events.emit(UserEvent("notification", "updated", 1, JsonObject(emptyMap()), false))
            runCurrent()
            assertTrue(vm.state.value.busy)
            coVerify(exactly = 1) { repository.notifications(false) }
            coEvery { repository.notifications(false) } returns listOf(item.copy(read = true))
            preferences.complete(NotificationPreferences(emptyMap()))
            advanceUntilIdle()
            assertFalse(vm.state.value.busy)
            assertTrue(vm.state.value.preferencesOpen)
            assertTrue(
                vm.state.value.items
                    .single()
                    .read,
            )
        }

    private fun start(items: List<NotificationItem>): NotificationsViewModel {
        every { userEvents.events } returns MutableSharedFlow()
        coEvery { repository.notifications(false) } returns items
        return NotificationsViewModel(repository, userEvents, pushRegistration)
    }

    private fun notification(
        id: String,
        archived: Boolean,
    ) = NotificationItem(
        id = id,
        title = "Notification $id",
        preview = "Preview",
        body = null,
        read = false,
        archived = archived,
        priority = "normal",
        createdAt = null,
        href = null,
    )
}
