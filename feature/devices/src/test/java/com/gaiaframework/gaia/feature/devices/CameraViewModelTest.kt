package com.gaiaframework.gaia.feature.devices

import com.gaiaframework.gaia.core.domain.features.CameraRepository
import com.gaiaframework.gaia.core.domain.features.ConnectedDeviceRepository
import com.gaiaframework.gaia.core.model.CameraCapabilities
import com.gaiaframework.gaia.core.model.CameraProfile
import com.gaiaframework.gaia.core.model.CameraSession
import com.gaiaframework.gaia.core.model.CameraSource
import com.gaiaframework.gaia.core.model.CameraStartRequest
import com.gaiaframework.gaia.core.model.CameraViewerGrant
import com.gaiaframework.gaia.core.model.ConnectedDevice
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class CameraViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private val repository = mockk<CameraRepository>()
    private val devices = mockk<ConnectedDeviceRepository>()
    private val camera =
        ConnectedDevice(
            "owned-camera",
            "Fixture",
            "online",
            null,
            emptyList(),
            null,
            realtimeMediaSources =
                listOf(
                    CameraSource(
                        "camera",
                        "Fixture camera",
                        listOf("video"),
                        listOf(CameraProfile("720p", "video", "h264", 1280, 720, 15)),
                        listOf("whip"),
                    ),
                ),
        )
    private val session =
        CameraSession(
            "owned-session",
            camera.id,
            "camera",
            "720p",
            "live",
            2,
            "2026-10-17T12:01:00Z",
            "2026-10-17T12:05:00Z",
            "2026-10-17T12:00:00Z",
            "2026-10-17T12:00:00Z",
        )

    @Test fun `ambiguous start is not replayed and explicit retry keeps its idempotency key`() =
        runTest(main.dispatcher) {
            val requests = mutableListOf<CameraStartRequest>()
            foundation()
            coEvery { repository.start(any()) } coAnswers {
                requests += firstArg<CameraStartRequest>()
                if (requests.size == 1) throw IOException("unconfirmed")
                session
            }
            val vm = CameraViewModel(repository, devices)
            advanceUntilIdle()
            vm.onAction(CameraAction.Start)
            vm.onAction(CameraAction.Start)
            advanceUntilIdle()
            assertEquals(1, requests.size)
            assertNotNull(vm.state.value.error)
            vm.onAction(CameraAction.Start)
            advanceUntilIdle()
            assertEquals(2, requests.size)
            assertTrue(requests.first().idempotencyKey.isNotBlank())
            assertEquals(requests.first(), requests.last())
            assertEquals(session.id, vm.state.value.selectedId)
        }

    @Test fun `leaving discards a late grant without stopping the remote stream`() =
        runTest(main.dispatcher) {
            foundation()
            val pending = CompletableDeferred<CameraViewerGrant>()
            coEvery { repository.viewer(session.id) } coAnswers { pending.await() }
            val vm = CameraViewModel(repository, devices)
            advanceUntilIdle()
            vm.onAction(CameraAction.Select(session.id))
            advanceUntilIdle()
            vm.onAction(CameraAction.Watch)
            runCurrent()
            vm.onAction(CameraAction.Pause)
            pending.complete(CameraViewerGrant("wss://media.example.test", "fixture", "2026-10-17T12:01:00Z"))
            advanceUntilIdle()
            assertNull(vm.state.value.viewer)
            coVerify(exactly = 0) { repository.stop(any()) }
        }

    @Test fun `an unavailable selected camera is not silently replaced`() {
        val state = CameraUiState(devices = listOf(camera), capabilities = CameraCapabilities(true, true, true), loading = false)
        val original = CameraStartForm("missing-camera", "private-source", "old-quality")
        assertEquals(original, state.normalizedForm(original))
        assertFalse(state.copy(form = original).canStart)
    }

    @Test fun `offline camera cannot start and stop needs confirmation`() =
        runTest(main.dispatcher) {
            foundation()
            coEvery { devices.devices() } returns listOf(camera.copy(status = "offline"))
            val vm = CameraViewModel(repository, devices)
            advanceUntilIdle()
            vm.onAction(CameraAction.Start)
            advanceUntilIdle()
            vm.onAction(CameraAction.ConfirmStop)
            advanceUntilIdle()
            coVerify(exactly = 0) { repository.start(any()) }
            coVerify(exactly = 0) { repository.stop(any()) }
            assertNotNull(vm.state.value.error)
        }

    private fun foundation() {
        coEvery { devices.devices() } returns listOf(camera)
        coEvery { repository.capabilities() } returns CameraCapabilities(true, true, true)
        coEvery { repository.sessions() } returns emptyList()
        coEvery { repository.session(session.id) } returns session
        coEvery { repository.recordings(session.id) } returns emptyList()
        coEvery { repository.analyses(session.id) } returns emptyList()
    }

    @Test fun `foreground polling does not cancel slow initial discovery`() =
        runTest(main.dispatcher) {
            foundation()
            val pending = CompletableDeferred<CameraCapabilities>()
            coEvery { repository.capabilities() } coAnswers { pending.await() }
            val vm = CameraViewModel(repository, devices)
            vm.onAction(CameraAction.Resume)
            advanceTimeBy(7_000)
            runCurrent()
            assertTrue(vm.state.value.loading)
            pending.complete(CameraCapabilities(true, true, true))
            runCurrent()
            vm.onAction(CameraAction.Pause)
            advanceUntilIdle()
            assertFalse(vm.state.value.loading)
            assertEquals(camera.id, vm.state.value.form.deviceId)
            coVerify(exactly = 1) { repository.capabilities() }
        }

    @Test fun `a stale refresh cannot restore live after a confirmed stop`() =
        runTest(main.dispatcher) {
            foundation()
            coEvery { repository.stop(session.id) } returns session.copy(state = "stopped", revision = 3)
            val vm = CameraViewModel(repository, devices)
            advanceUntilIdle()
            vm.onAction(CameraAction.Select(session.id))
            advanceUntilIdle()
            vm.onAction(CameraAction.RequestStop(session.id))
            vm.onAction(CameraAction.ConfirmStop)
            advanceUntilIdle()
            assertEquals(
                "stopped",
                vm.state.value.session
                    ?.state,
            )
            assertEquals(
                3L,
                vm.state.value.session
                    ?.revision,
            )
        }
}
