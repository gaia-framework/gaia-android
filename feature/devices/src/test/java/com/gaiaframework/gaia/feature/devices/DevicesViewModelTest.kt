package com.gaiaframework.gaia.feature.devices

import com.gaiaframework.gaia.core.domain.features.ConnectedDeviceRepository
import com.gaiaframework.gaia.core.domain.features.DeviceEventQuery
import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.model.DeviceEvent
import com.gaiaframework.gaia.core.model.DeviceEventRule
import com.gaiaframework.gaia.core.model.DeviceRuleEffect
import com.gaiaframework.gaia.core.model.RotatedDeviceCredential
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DevicesViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<ConnectedDeviceRepository>()

    @Test
    fun `closing details ignores an in-flight response`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad()
            val response = CompletableDeferred<ConnectedDevice>()
            coEvery { repository.device("device-1") } coAnswers { response.await() }
            coEvery { repository.connections(any()) } returns emptyList()
            coEvery { repository.audit(any()) } returns emptyList()
            val vm = DevicesViewModel(repository)
            advanceUntilIdle()

            vm.onAction(DevicesAction.OpenDevice(device()))
            runCurrent()
            assertEquals(
                "device-1",
                vm.state.value.selectedDevice
                    ?.id,
            )
            assertTrue(vm.state.value.detailLoading)
            vm.onAction(DevicesAction.CloseDevice)
            response.complete(device())
            advanceUntilIdle()

            assertNull(vm.state.value.selectedDevice)
            assertFalse(vm.state.value.detailLoading)
        }

    @Test
    fun `opening another device ignores a late detail failure`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad()
            val response = CompletableDeferred<ConnectedDevice>()
            val other = device().copy(id = "other", name = "Other device")
            coEvery { repository.device("device-1") } coAnswers { response.await() }
            coEvery { repository.device("other") } returns other
            coEvery { repository.connections(any()) } returns emptyList()
            coEvery { repository.audit(any()) } returns emptyList()
            val vm = DevicesViewModel(repository)
            advanceUntilIdle()

            vm.onAction(DevicesAction.OpenDevice(device()))
            runCurrent()
            vm.onAction(DevicesAction.OpenDevice(other))
            runCurrent()
            response.completeExceptionally(IllegalStateException("stale failure"))
            advanceUntilIdle()

            assertEquals(other, vm.state.value.selectedDevice)
            assertNull(vm.state.value.detailError)
            assertFalse(vm.state.value.detailLoading)
        }

    @Test
    fun `device event navigation scopes the query and rule creation retains the device`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad()
            coEvery { repository.device(any()) } returns device()
            coEvery { repository.connections(any()) } returns emptyList()
            coEvery { repository.audit(any()) } returns emptyList()
            val vm = DevicesViewModel(repository)
            advanceUntilIdle()
            vm.onAction(DevicesAction.OpenDevice(device()))
            advanceUntilIdle()
            vm.onAction(DevicesAction.OpenRule(deviceId = "device-1"))
            assertEquals(
                "device-1",
                vm.state.value.ruleEditor
                    ?.deviceId,
            )
            vm.onAction(DevicesAction.CloseRule)
            assertEquals(
                "device-1",
                vm.state.value.selectedDevice
                    ?.id,
            )

            vm.onAction(DevicesAction.ViewDeviceEvents("device-1"))
            advanceUntilIdle()

            assertNull(vm.state.value.selectedDevice)
            assertEquals(DeviceFleetTab.Events, vm.state.value.tab)
            coVerify { repository.events(DeviceEventQuery(deviceId = "device-1", limit = 50)) }
        }

    @Test
    fun `deleting the selected device closes its details`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad()
            coEvery { repository.device(any()) } returns device()
            coEvery { repository.connections(any()) } returns emptyList()
            coEvery { repository.audit(any()) } returns emptyList()
            coEvery { repository.delete("device-1") } returns Unit
            val vm = DevicesViewModel(repository)
            advanceUntilIdle()
            vm.onAction(DevicesAction.OpenDevice(device()))
            advanceUntilIdle()
            vm.onAction(DevicesAction.Delete("device-1"))
            advanceUntilIdle()

            assertNull(vm.state.value.selectedDevice)
            coVerify(exactly = 1) { repository.delete("device-1") }
        }

    @Test
    fun `online and connected server statuses both count as online`() {
        assertTrue(isDeviceOnline("online"))
        assertTrue(isDeviceOnline("connected"))
        assertFalse(isDeviceOnline("offline"))
        assertFalse(isDeviceOnline("revoked"))
    }

    @Test
    fun `initial refresh combines fleet families`() =
        runTest(mainDispatcherRule.dispatcher) {
            val device = device()
            val event = event("initial")
            stubInitialLoad(devices = listOf(device), events = listOf(event))

            val viewModel = DevicesViewModel(repository)
            advanceUntilIdle()

            assertEquals(listOf(device), viewModel.state.value.devices)
            assertEquals(listOf(event), viewModel.state.value.events)
            assertFalse(viewModel.state.value.loading)
            assertNull(viewModel.state.value.error)
        }

    @Test
    fun `event pagination trims filters and appends the next page`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad()
            val firstPage = List(50) { index -> event("first-$index") }
            val secondPage = listOf(event("second"))
            val firstQuery =
                DeviceEventQuery(
                    deviceId = "device-1",
                    eventType = "motion",
                    severity = "high",
                    limit = 50,
                    offset = 0,
                )
            val secondQuery = firstQuery.copy(offset = 50)
            coEvery { repository.events(firstQuery) } returns firstPage
            coEvery { repository.events(secondQuery) } returns secondPage
            val viewModel = DevicesViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(
                DevicesAction.UpdateFilters(
                    DeviceFilters(
                        deviceId = " device-1 ",
                        eventType = " motion ",
                        severity = " high ",
                    ),
                ),
            )
            viewModel.onAction(DevicesAction.SelectTab(DeviceFleetTab.Events))
            advanceUntilIdle()

            assertEquals(firstPage, viewModel.state.value.events)
            assertTrue(viewModel.state.value.hasMore)
            assertEquals(0, viewModel.state.value.offset)

            viewModel.onAction(DevicesAction.LoadMore)
            advanceUntilIdle()

            assertEquals(firstPage + secondPage, viewModel.state.value.events)
            assertFalse(viewModel.state.value.hasMore)
            assertEquals(50, viewModel.state.value.offset)
            coVerify(exactly = 1) { repository.events(secondQuery) }
        }

    @Test
    fun `rotated credential is transient and dismissible`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad()
            val credential =
                RotatedDeviceCredential(
                    deviceId = "device-1",
                    runtimeKind = "desktop",
                    keyPrefix = "gaia_device",
                    deviceKey = "one-time-secret",
                )
            coEvery { repository.rotateCredential("device-1") } returns credential
            val viewModel = DevicesViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(DevicesAction.RotateCredential("device-1"))
            advanceUntilIdle()

            assertEquals(credential, viewModel.state.value.rotatedCredential)
            assertNull(viewModel.state.value.actionKey)

            viewModel.onAction(DevicesAction.DismissCredential)

            assertNull(viewModel.state.value.rotatedCredential)
        }

    @Test
    fun `successful rule save clears the busy state before another edit`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad()
            val savedRule = eventRule()
            coEvery { repository.saveEventRule(null, any()) } returns savedRule
            val viewModel = DevicesViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(DevicesAction.OpenRule())
            viewModel.onAction(
                DevicesAction.UpdateRule(
                    DeviceRuleEditor(
                        name = savedRule.name,
                        eventType = savedRule.eventType,
                    ),
                ),
            )
            viewModel.onAction(DevicesAction.SaveRule)
            advanceUntilIdle()

            assertNull(viewModel.state.value.actionKey)
            assertNull(viewModel.state.value.ruleEditor)

            viewModel.onAction(DevicesAction.OpenRule(savedRule))

            assertEquals(
                savedRule.id,
                viewModel.state.value.ruleEditor
                    ?.id,
            )
            assertNull(viewModel.state.value.actionKey)
        }

    @Test
    fun `successful fleet mutation clears the busy state`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad(devices = listOf(device()))
            coEvery { repository.disconnect("device-1") } returns Unit
            val viewModel = DevicesViewModel(repository)
            advanceUntilIdle()

            viewModel.onAction(DevicesAction.Disconnect("device-1"))
            advanceUntilIdle()

            assertNull(viewModel.state.value.actionKey)
            coVerify(exactly = 1) { repository.disconnect("device-1") }
        }

    private fun stubInitialLoad(
        devices: List<ConnectedDevice> = emptyList(),
        events: List<DeviceEvent> = emptyList(),
    ) {
        coEvery { repository.devices() } returns devices
        coEvery { repository.events(any()) } returns events
        coEvery { repository.commands(any()) } returns emptyList()
        coEvery { repository.eventRules(limit = 50) } returns emptyList()
        coEvery { repository.enrollments(limit = 50) } returns emptyList()
    }

    private fun device() =
        ConnectedDevice(
            id = "device-1",
            name = "Desktop",
            status = "online",
            health = "healthy",
            capabilities = listOf("commands"),
            lastSeenAt = null,
        )

    private fun event(id: String) =
        DeviceEvent(
            id = id,
            deviceId = "device-1",
            eventType = "motion",
            severity = "high",
            payloadSummary = "Motion detected",
            occurredAt = null,
            receivedAt = null,
        )

    private fun eventRule() =
        DeviceEventRule(
            id = "rule-1",
            name = "Acceptance rule",
            enabled = true,
            deviceId = null,
            eventType = "acceptance.event",
            condition = null,
            cooldownSeconds = 300,
            failureBackoffSeconds = 60,
            hourlyAttemptLimit = 12,
            effects = listOf(DeviceRuleEffect(type = "notify", delivery = "notification_only")),
            lastTriggeredAt = null,
            attemptCount = 0,
            failureCount = 0,
        )
}
