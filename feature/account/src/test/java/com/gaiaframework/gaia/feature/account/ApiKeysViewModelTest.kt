package com.gaiaframework.gaia.feature.account

import com.gaiaframework.gaia.core.domain.features.ApiKeyRepository
import com.gaiaframework.gaia.core.domain.features.ApiKeySignInRequired
import com.gaiaframework.gaia.core.model.ApiKeySecret
import com.gaiaframework.gaia.core.model.PersonalApiKey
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ApiKeysViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private val repository = mockk<ApiKeyRepository>()
    private val key = PersonalApiKey("owned-key", "Fixture", null)

    @Test fun `creation is claimed before launching and the secret is discarded on leaving`() =
        runTest(main.dispatcher) {
            coEvery { repository.keys() } returns emptyList()
            val pending = CompletableDeferred<ApiKeySecret>()
            coEvery { repository.create("Fixture") } coAnswers { pending.await() }
            val vm = ApiKeysViewModel(repository)
            advanceUntilIdle()
            vm.onAction(ApiKeysAction.New)
            vm.onAction(ApiKeysAction.Name(" Fixture "))
            vm.onAction(ApiKeysAction.Create)
            vm.onAction(ApiKeysAction.Create)
            runCurrent()
            assertTrue(vm.state.value.busy)
            vm.onAction(ApiKeysAction.HideSecret)
            pending.complete(ApiKeySecret("fixture-secret"))
            advanceUntilIdle()
            assertNull(vm.state.value.secret)
            assertFalse(vm.state.value.creating)
            coVerify(exactly = 1) { repository.create("Fixture") }
        }

    @Test fun `a newly created secret is shown once and never appears in diagnostic rendering`() =
        runTest(main.dispatcher) {
            coEvery { repository.keys() } returns emptyList()
            coEvery { repository.create("Fixture") } returns ApiKeySecret("fixture-secret")
            val vm = ApiKeysViewModel(repository)
            advanceUntilIdle()
            vm.onAction(ApiKeysAction.New)
            vm.onAction(ApiKeysAction.Name("Fixture"))
            vm.onAction(ApiKeysAction.Create)
            advanceUntilIdle()
            assertEquals(
                "fixture-secret",
                vm.state.value.secret
                    ?.reveal(),
            )
            assertFalse(
                vm.state.value
                    .toString()
                    .contains("fixture-secret"),
            )
            vm.onAction(ApiKeysAction.HideSecret)
            assertNull(vm.state.value.secret)
            vm.onAction(ApiKeysAction.Refresh)
            advanceUntilIdle()
            assertNull(vm.state.value.secret)
        }

    @Test fun `failed refresh retains key metadata and allows an explicit retry`() =
        runTest(main.dispatcher) {
            coEvery { repository.keys() } returns listOf(key)
            val vm = ApiKeysViewModel(repository)
            advanceUntilIdle()
            coEvery { repository.keys() } throws IOException("offline")
            vm.onAction(ApiKeysAction.Refresh)
            advanceUntilIdle()
            assertEquals(listOf(key), vm.state.value.keys)
            assertNotNull(vm.state.value.error)
            coEvery { repository.keys() } returns emptyList()
            vm.onAction(ApiKeysAction.Refresh)
            advanceUntilIdle()
            assertTrue(
                vm.state.value.keys
                    .isEmpty(),
            )
            assertNull(vm.state.value.error)
        }

    @Test fun `fresh sign in requirements are actionable without an automatic creation retry`() =
        runTest(main.dispatcher) {
            coEvery { repository.keys() } returns emptyList()
            coEvery { repository.create("Fixture") } throws ApiKeySignInRequired()
            val vm = ApiKeysViewModel(repository)
            advanceUntilIdle()
            vm.onAction(ApiKeysAction.New)
            vm.onAction(ApiKeysAction.Name("Fixture"))
            vm.onAction(ApiKeysAction.Create)
            advanceUntilIdle()
            assertEquals("Sign in again before creating an API key.", vm.state.value.error)
            vm.onAction(ApiKeysAction.Create)
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.create(any()) }
        }

    @Test fun `revoke needs a confirmed candidate and ignores duplicate submissions`() =
        runTest(main.dispatcher) {
            coEvery { repository.keys() } returns listOf(key)
            val pending = CompletableDeferred<Unit>()
            coEvery { repository.revoke(key.id) } coAnswers { pending.await() }
            val vm = ApiKeysViewModel(repository)
            advanceUntilIdle()
            vm.onAction(ApiKeysAction.Revoke)
            runCurrent()
            coVerify(exactly = 0) { repository.revoke(any()) }
            vm.onAction(ApiKeysAction.RequestRevoke(key))
            vm.onAction(ApiKeysAction.Revoke)
            vm.onAction(ApiKeysAction.Revoke)
            runCurrent()
            pending.complete(Unit)
            advanceUntilIdle()
            assertTrue(
                vm.state.value.keys
                    .isEmpty(),
            )
            coVerify(exactly = 1) { repository.revoke(key.id) }
        }
}
