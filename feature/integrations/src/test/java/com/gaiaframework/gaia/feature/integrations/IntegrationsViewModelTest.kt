package com.gaiaframework.gaia.feature.integrations

import com.gaiaframework.gaia.core.domain.features.IntegrationRepository
import com.gaiaframework.gaia.core.model.AvailableIntegration
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.IntegrationAccount
import com.gaiaframework.gaia.core.model.NativeExternalFlow
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import com.gaiaframework.gaia.core.model.NativeExternalStatus
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IntegrationsViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<IntegrationRepository>()

    @Test
    fun `failed account decoding exposes safe retry guidance without response snippets`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.available() } returns emptyList()
            coEvery { repository.accounts() } throws IllegalStateException("Unexpected JSON token; private provider response")
            val viewModel = IntegrationsViewModel(repository, configuration())

            advanceUntilIdle()

            assertEquals("The integration operation failed. Refresh and try again.", viewModel.state.value.error)
            assertFalse(viewModel.state.value.loading)
            assertFalse(
                viewModel.state.value.error
                    .orEmpty()
                    .contains("private"),
            )
        }

    @Test
    fun `initial refresh combines availability and account metadata`() =
        runTest(mainDispatcherRule.dispatcher) {
            val available = availableIntegration()
            val account = account()
            coEvery { repository.available() } returns listOf(available)
            coEvery { repository.accounts() } returns listOf(account)

            val viewModel = IntegrationsViewModel(repository, configuration())
            advanceUntilIdle()

            assertEquals(listOf(available), viewModel.state.value.available)
            assertEquals(listOf(account), viewModel.state.value.accounts)
            assertFalse(viewModel.state.value.loading)
        }

    @Test
    fun `connect uses the exact native callback and exposes a one shot browser url`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.available() } returns emptyList()
            coEvery { repository.accounts() } returns emptyList()
            coEvery {
                repository.beginOAuth(
                    provider = "github",
                    redirectUri = "https://chat.example.test/integrations/native/android/callback",
                    challenge = any(),
                )
            } returns "https://provider.example.test/authorize"
            val viewModel = IntegrationsViewModel(repository, configuration())
            advanceUntilIdle()

            viewModel.onAction(IntegrationsAction.Connect("github"))
            advanceUntilIdle()

            assertEquals("https://provider.example.test/authorize", viewModel.state.value.pendingUrl)
            assertTrue(viewModel.state.value.awaitingExternalReturn)
            viewModel.onAction(IntegrationsAction.BrowserOpened)
            assertNull(viewModel.state.value.pendingUrl)
        }

    @Test
    fun `primary selection fails closed without provider account id`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.available() } returns emptyList()
            coEvery { repository.accounts() } returns emptyList()
            val viewModel = IntegrationsViewModel(repository, configuration())
            advanceUntilIdle()

            viewModel.onAction(
                IntegrationsAction.SetPrimary(account().copy(providerAccountId = null)),
            )

            assertEquals("Missing provider account id.", viewModel.state.value.error)
            coVerify(exactly = 0) { repository.setPrimary(any(), any()) }
        }

    @Test
    fun `typed integration success refreshes accounts once and reports the provider`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.available() } returns emptyList()
            coEvery { repository.accounts() } returns listOf(account())
            val viewModel = IntegrationsViewModel(repository, configuration())
            advanceUntilIdle()
            val result =
                NativeExternalReturn(
                    generation = 21,
                    flow = NativeExternalFlow.INTEGRATION,
                    provider = "github",
                    status = NativeExternalStatus.SUCCESS,
                )

            viewModel.onAction(IntegrationsAction.ExternalReturn(result))
            advanceUntilIdle()

            coVerify(exactly = 2) { repository.accounts() }
            assertEquals("GitHub connected successfully.", viewModel.state.value.message)
            assertNull(viewModel.state.value.error)

            viewModel.onAction(IntegrationsAction.ExternalReturn(result))
            advanceUntilIdle()

            coVerify(exactly = 2) { repository.accounts() }

            viewModel.onAction(
                IntegrationsAction.ExternalReturn(
                    result.copy(
                        generation = 20,
                        status = NativeExternalStatus.ERROR,
                        errorMessage = "Stale callback",
                    ),
                ),
            )
            advanceUntilIdle()

            assertEquals("GitHub connected successfully.", viewModel.state.value.message)
            assertNull(viewModel.state.value.error)
        }

    @Test
    fun `typed integration error survives the authoritative refresh`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.available() } returns emptyList()
            coEvery { repository.accounts() } returns emptyList()
            val viewModel = IntegrationsViewModel(repository, configuration())
            advanceUntilIdle()

            viewModel.onAction(
                IntegrationsAction.ExternalReturn(
                    NativeExternalReturn(
                        generation = 22,
                        flow = NativeExternalFlow.INTEGRATION,
                        provider = "spotify",
                        status = NativeExternalStatus.ERROR,
                        errorMessage = "Spotify authorization was cancelled.",
                    ),
                ),
            )
            advanceUntilIdle()

            assertEquals("Spotify authorization was cancelled.", viewModel.state.value.error)
            assertNull(viewModel.state.value.message)
        }

    @Test
    fun `success callback cannot claim an integration absent from canonical accounts`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.available() } returns emptyList()
            coEvery { repository.accounts() } returns emptyList()
            val viewModel = IntegrationsViewModel(repository, configuration())
            advanceUntilIdle()

            viewModel.onAction(
                IntegrationsAction.ExternalReturn(
                    NativeExternalReturn(
                        generation = 23,
                        flow = NativeExternalFlow.INTEGRATION,
                        provider = "github",
                        status = NativeExternalStatus.SUCCESS,
                    ),
                ),
            )
            advanceUntilIdle()

            assertEquals(
                "GitHub was not connected. Restart the flow and try again.",
                viewModel.state.value.error,
            )
            assertNull(viewModel.state.value.message)
        }

    @Test
    fun `MCP management is available for confirmed deployments`() =
        runTest(mainDispatcherRule.dispatcher) {
            coEvery { repository.available() } returns emptyList()
            coEvery { repository.accounts() } returns emptyList()
            val config = configuration().copy(confirmedIssuer = "https://api.example.test")
            assertEquals(true, IntegrationsViewModel(repository, config).state.value.canManageMcp)
            assertEquals(false, IntegrationsViewModel(repository, configuration()).state.value.canManageMcp)
        }

    private fun configuration() =
        EnvironmentConfiguration(
            name = "development",
            apiBaseUrl = "https://api.example.test/v1",
            webBaseUrl = "https://chat.example.test",
            oauthClientId = "gaia-android",
            oauthCallbackUrl = "https://chat.example.test/oauth/native/android/callback",
            accountAccessCallbackUrl = "https://chat.example.test/account-access/native/android/callback",
            integrationCallbackUrl = "https://chat.example.test/integrations/native/android/callback",
        )

    private fun availableIntegration() =
        AvailableIntegration(
            provider = "github",
            name = "GitHub",
            description = null,
            enabled = true,
            supportsAppInstallFlow = true,
        )

    private fun account() =
        IntegrationAccount(
            id = "account",
            provider = "github",
            displayName = "GitHub account",
            connected = true,
            primary = false,
            scopes = listOf("repo"),
            providerAccountId = "provider-account",
        )
}
