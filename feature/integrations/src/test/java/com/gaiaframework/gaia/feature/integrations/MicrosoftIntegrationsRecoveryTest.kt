package com.gaiaframework.gaia.feature.integrations

import com.gaiaframework.gaia.core.domain.features.MicrosoftIntegrationRepository
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.MicrosoftIntegrationAccount
import com.gaiaframework.gaia.core.model.MicrosoftIntegrationAccounts
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MicrosoftIntegrationsRecoveryTest {
    @get:Rule val dispatcher = MainDispatcherRule()
    private val repository = mockk<MicrosoftIntegrationRepository>()
    private val configuration =
        EnvironmentConfiguration(
            name = "development",
            apiBaseUrl = "https://api.example.test/v1",
            webBaseUrl = "https://chat.example.test",
            oauthClientId = "gaia-android",
            oauthCallbackUrl = "https://chat.example.test/oauth/native/android/callback",
            accountAccessCallbackUrl = "https://chat.example.test/account-access/native/android/callback",
            integrationCallbackUrl = "https://chat.example.test/integrations/native/android/callback",
        )

    @Test
    fun `failed canonical reload blocks stale account writes until refresh succeeds`() =
        runTest(dispatcher.dispatcher) {
            val old = MicrosoftIntegrationAccount("one", "one@example.test", enabledCapabilities = listOf("outlook.read"))
            var canonical = old
            var available = true
            coEvery { repository.accounts() } coAnswers {
                check(available) { "Synthetic canonical read unavailable" }
                MicrosoftIntegrationAccounts(listOf(canonical))
            }
            coEvery { repository.capabilities("one", any()) } coAnswers {
                canonical = canonical.copy(enabledCapabilities = secondArg())
            }
            val vm = createViewModel()
            advanceUntilIdle()
            available = false

            vm.connect(old.copy(enabledCapabilities = listOf("outlook.read", "outlook.send")))
            advanceUntilIdle()
            assertFalse(vm.state.value.busy)
            assertTrue(vm.state.value.accountsRefreshRequired)
            assertTrue(vm.state.value.accountActionsBlocked)
            assertTrue(vm.state.value.error != null)
            vm.connect(old)
            vm.saveCapabilities(old, old.enabledCapabilities.toSet())
            vm.default(old, "outlook")
            vm.disconnect(old)
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.capabilities(any(), any()) }
            coVerify(exactly = 0) { repository.start(any(), any(), any()) }
            coVerify(exactly = 0) { repository.default(any(), any()) }
            coVerify(exactly = 0) { repository.disconnect(any()) }

            available = true
            vm.refresh()
            advanceUntilIdle()
            assertEquals(
                canonical,
                vm.state.value.accounts.accounts
                    .single(),
            )
            assertFalse(vm.state.value.accountsRefreshRequired)
            assertFalse(vm.state.value.accountActionsBlocked)
            vm.saveCapabilities(canonical, setOf("outlook.read"))
            advanceUntilIdle()
            coVerify(exactly = 2) { repository.capabilities(any(), any()) }
            assertEquals(listOf("outlook.read"), canonical.enabledCapabilities)
        }

    private fun createViewModel() = MicrosoftIntegrationsViewModel(repository, configuration).also { it.authenticatedSession(1L) }
}
