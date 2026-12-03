package com.gaiaframework.gaia.feature.account

import com.gaiaframework.gaia.core.domain.features.AccountRepository
import com.gaiaframework.gaia.core.domain.features.AccountSecurityRepository
import com.gaiaframework.gaia.core.domain.features.AuthorizationSessionRepository
import com.gaiaframework.gaia.core.model.AccountAccessCapabilities
import com.gaiaframework.gaia.core.model.AccountAuthenticator
import com.gaiaframework.gaia.core.model.AccountIdentity
import com.gaiaframework.gaia.core.model.AccountProfile
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.HostedPasskeyAction
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.IdentityLinkResult
import com.gaiaframework.gaia.core.model.NativeExternalFlow
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import com.gaiaframework.gaia.core.model.NativeExternalStatus
import com.gaiaframework.gaia.core.model.PasskeyChallenge
import com.gaiaframework.gaia.core.model.TotpEnrollment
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
import kotlin.coroutines.Continuation
import kotlin.coroutines.suspendCoroutine

@OptIn(ExperimentalCoroutinesApi::class)
class AccountViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val repository = mockk<AccountRepository>()
    private val securityRepository = mockk<AccountSecurityRepository>()
    private val sessionRepository = mockk<AuthorizationSessionRepository>()
    private val assurance = mockk<AccountAssuranceUseCase>()

    @Test
    fun `hosted identity link is exposed once then refreshes after external return`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad()
            val link =
                IdentityLinkResult.HostedProvider(
                    provider = "google",
                    authorizationUrl = "https://chat.example.test/account-access/google",
                    expiresAt = "2026-08-23T12:05:00Z",
                )
            coEvery {
                assurance.execute(ProtectedAccountAction.LinkIdentity("google"), null)
            } returns ProtectedAccountResult(message = "Continue linking.", identityLink = link)
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.onAction(AccountAction.LinkIdentity("google"))
            advanceUntilIdle()

            assertEquals(link, viewModel.state.value.pendingIdentityLink)
            assertFalse(viewModel.state.value.awaitingExternalReturn)

            viewModel.onAction(AccountAction.ExternalLinkOpened)
            assertNull(viewModel.state.value.pendingIdentityLink)
            assertTrue(viewModel.state.value.awaitingExternalReturn)

            viewModel.onAction(AccountAction.ExternalReturn())
            advanceUntilIdle()

            coVerify(exactly = 2) { repository.profile() }
            assertFalse(viewModel.state.value.awaitingExternalReturn)
            assertFalse(viewModel.state.value.loading)

            viewModel.onAction(AccountAction.ExternalReturn())
            advanceUntilIdle()

            coVerify(exactly = 2) { repository.profile() }
        }

    @Test
    fun `typed Microsoft success refreshes canonical profile and remains successful`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad(profile = profile(identityProvider = "msentra"))
            val viewModel = viewModel()
            advanceUntilIdle()
            val result =
                NativeExternalReturn(
                    generation = 41,
                    flow = NativeExternalFlow.ACCOUNT_ACCESS,
                    provider = "msentra",
                    status = NativeExternalStatus.SUCCESS,
                )

            viewModel.onAction(AccountAction.ExternalReturn(result))
            advanceUntilIdle()

            coVerify(exactly = 2) { repository.profile() }
            assertEquals("Microsoft linked successfully.", viewModel.state.value.message)
            assertNull(viewModel.state.value.error)

            viewModel.onAction(AccountAction.ExternalReturn(result))
            advanceUntilIdle()

            coVerify(exactly = 2) { repository.profile() }

            viewModel.onAction(
                AccountAction.ExternalReturn(
                    result.copy(
                        generation = 40,
                        status = NativeExternalStatus.ERROR,
                        errorMessage = "Stale callback",
                    ),
                ),
            )
            advanceUntilIdle()

            assertEquals("Microsoft linked successfully.", viewModel.state.value.message)
            assertNull(viewModel.state.value.error)
        }

    @Test
    fun `already linked Microsoft account has its own confirmation after refresh`() = runTest(mainDispatcherRule.dispatcher) {
        stubInitialLoad(profile = profile(identityProvider = "msentra"))
        val model = viewModel()
        advanceUntilIdle()

        model.onAction(AccountAction.ExternalReturn(NativeExternalReturn(
            generation = 1,
            flow = NativeExternalFlow.ACCOUNT_ACCESS,
            provider = "msentra",
            status = NativeExternalStatus.SUCCESS,
            alreadyLinked = true,
        )))
        advanceUntilIdle()

        coVerify(exactly = 2) { repository.profile() }
        assertEquals("This Microsoft account is already linked.", model.state.value.message)
        assertNull(model.state.value.error)
    }

    @Test
    fun `typed provider failure preserves the specific callback error while refreshing`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad()
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.onAction(
                AccountAction.ExternalReturn(
                    NativeExternalReturn(
                        generation = 42,
                        flow = NativeExternalFlow.ACCOUNT_ACCESS,
                        provider = "google",
                        status = NativeExternalStatus.ERROR,
                        errorMessage = "The linking request expired. Start again.",
                        errorCode = "identity_link_expired",
                    ),
                ),
            )
            advanceUntilIdle()

            coVerify(exactly = 2) { repository.profile() }
            assertEquals("The linking request expired. Start again.", viewModel.state.value.error)
            assertNull(viewModel.state.value.message)
        }

    @Test
    fun `success callback cannot claim a link missing from the canonical profile`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad()
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.onAction(
                AccountAction.ExternalReturn(
                    NativeExternalReturn(
                        generation = 43,
                        flow = NativeExternalFlow.ACCOUNT_ACCESS,
                        provider = "msentra",
                        status = NativeExternalStatus.SUCCESS,
                    ),
                ),
            )
            advanceUntilIdle()

            assertEquals(
                "Microsoft was not linked. Restart the flow and try again.",
                viewModel.state.value.error,
            )
            assertNull(viewModel.state.value.message)
        }

    @Test
    fun `native Google credential is completed then verified against the canonical profile`() =
        runTest(mainDispatcherRule.dispatcher) {
            val initial = profile()
            val linked = profile(identityProvider = "google")
            stubInitialLoad(capabilities = capabilities())
            coEvery { repository.profile() } returnsMany listOf(initial, linked)
            coEvery { repository.completeGoogleIdentityLink("link-token", "google-id-token") } returns Unit
            coEvery {
                assurance.execute(ProtectedAccountAction.LinkIdentity("google"), null)
            } returns
                ProtectedAccountResult(
                    message = "Continue linking.",
                    identityLink =
                        IdentityLinkResult.NativeCredential(
                            provider = "google",
                            linkToken = "link-token",
                            expiresAt = "2026-08-23T12:05:00Z",
                        ),
                )
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.onAction(AccountAction.LinkIdentity("google"))
            advanceUntilIdle()

            val request = requireNotNull(viewModel.state.value.nativeIdentityLink)
            assertEquals("google", request.provider)
            assertEquals("google-client.apps.googleusercontent.com", request.serverClientId)

            viewModel.onAction(
                AccountAction.CompleteNativeIdentityLink(
                    provider = "google",
                    linkToken = "link-token",
                    credential = "google-id-token",
                ),
            )
            advanceUntilIdle()

            coVerify(exactly = 1) { repository.completeGoogleIdentityLink("link-token", "google-id-token") }
            assertEquals("Google linked successfully.", viewModel.state.value.message)
            assertNull(viewModel.state.value.error)
            assertNull(viewModel.state.value.nativeIdentityLink)
            assertFalse(viewModel.state.value.busy)
        }

    @Test
    fun `Microsoft linking rejects an unexpected native credential response`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad()
            coEvery {
                assurance.execute(ProtectedAccountAction.LinkIdentity("msentra"), null)
            } returns ProtectedAccountResult(
                message = "Continue linking.",
                identityLink = IdentityLinkResult.NativeCredential("msentra", "link-token", "2099-01-01"),
            )
            val viewModel = viewModel()
            advanceUntilIdle()
            viewModel.onAction(AccountAction.LinkIdentity("msentra"))
            advanceUntilIdle()

            assertNull(viewModel.state.value.nativeIdentityLink)
            assertNull(viewModel.state.value.pendingIdentityLink)
            assertEquals("GAIA returned an unsupported native Microsoft link flow.", viewModel.state.value.error)
        }

    @Test
    fun `native provider action string never exposes the provider credential`() {
        val action = AccountAction.CompleteNativeIdentityLink("google", "link-token", "provider-secret")

        assertEquals("CompleteNativeIdentityLink(provider=google)", action.toString())
        assertFalse(action.toString().contains("provider-secret"))
        assertFalse(action.toString().contains("link-token"))
    }

    @Test
    fun `assurance challenge is offered only when the account has a passkey`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad(profile = profile(withPasskey = true))
            coEvery {
                assurance.execute(ProtectedAccountAction.UnlinkIdentity("identity"), null)
            } throws
                GaiaServiceException(
                    statusCode = 403,
                    errorCode = "assurance_required",
                    message = "Verify with a passkey.",
                )
            val challenge =
                PasskeyChallenge(
                    challengeToken = "challenge",
                    expiresAt = "2026-08-23T12:05:00Z",
                    requestJson = "{}",
                )
            coEvery {
                assurance.start(ProtectedAccountAction.UnlinkIdentity("identity"))
            } returns challenge
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.onAction(AccountAction.UnlinkIdentity("identity"))
            advanceUntilIdle()

            assertTrue(viewModel.state.value.requiresPasskeyVerification)
            assertEquals("Verify with a passkey.", viewModel.state.value.error)

            viewModel.onAction(AccountAction.BeginPasskeyVerification)
            advanceUntilIdle()

            assertEquals(challenge, viewModel.state.value.passkeyVerificationRequest)
            assertFalse(viewModel.state.value.busy)
        }

    @Test
    fun `hosted passkey failure preserves the protected action for a retry`() = runTest(mainDispatcherRule.dispatcher) {
        stubInitialLoad(profile = profile(withPasskey = true))
        val protected = ProtectedAccountAction.UnlinkIdentity("identity")
        coEvery { assurance.execute(protected, null) } throws GaiaServiceException(403, "assurance_required", "Verify.")
        val browser =
            IdentityLinkResult.HostedProvider(
                "passkey_identity_linking",
                "https://chat.example.test/account-access",
                "2099-01-01T00:00:00Z",
            )
        coEvery { repository.startHostedPasskey(any(), any()) } returns HostedPasskeyAction("token", browser, 1)
        val model = viewModel("https://api.example.test")
        advanceUntilIdle()
        model.onAction(AccountAction.UnlinkIdentity("identity"))
        advanceUntilIdle()
        model.onAction(AccountAction.BeginPasskeyVerification)
        model.onAction(AccountAction.BeginPasskeyVerification)
        advanceUntilIdle()
        model.onAction(AccountAction.BeginPasskeyVerification)
        advanceUntilIdle()
        coVerify(exactly = 1) { repository.startHostedPasskey(any(), any()) }
        model.onAction(AccountAction.ExternalReturn(NativeExternalReturn(1, NativeExternalFlow.ACCOUNT_ACCESS,
            browser.provider, NativeExternalStatus.ERROR, "Cancelled by user", hostedAttemptId = 1)))
        advanceUntilIdle()
        assertTrue(model.state.value.requiresPasskeyVerification)
        assertEquals("Cancelled by user", model.state.value.error)
        coVerify(exactly = 0) { assurance.execute(protected, "token") }
    }

    @Test
    fun `hosted verification can reopen after a typed return and repeated browser dismissals`() = runTest(mainDispatcherRule.dispatcher) {
        stubInitialLoad(profile = profile(withPasskey = true))
        val protected = ProtectedAccountAction.UnlinkIdentity("identity")
        coEvery { assurance.execute(protected, null) } throws GaiaServiceException(403, "assurance_required", "Verify.")
        val browser = IdentityLinkResult.HostedProvider("passkey_identity_linking", "https://chat.example.test/verify", "2099-01-01")
        coEvery { repository.startHostedPasskey(any(), any()) } returns HostedPasskeyAction("token", browser, 1)
        val model = viewModel("https://api.example.test")
        advanceUntilIdle()
        model.onAction(AccountAction.UnlinkIdentity("identity"))
        advanceUntilIdle()
        val error = NativeExternalReturn(
            1, NativeExternalFlow.ACCOUNT_ACCESS, browser.provider, NativeExternalStatus.ERROR, hostedAttemptId = 1,
        )
        for (result in listOf(error, null, null)) {
            model.onAction(AccountAction.BeginPasskeyVerification)
            advanceUntilIdle()
            assertEquals(browser, model.state.value.pendingIdentityLink)
            model.onAction(AccountAction.ExternalLinkOpened)
            model.onAction(AccountAction.ExternalReturn(result))
            advanceUntilIdle()
            assertFalse(model.state.value.awaitingExternalReturn)
            assertTrue(model.state.value.requiresPasskeyVerification)
        }
        coVerify(exactly = 3) { repository.startHostedPasskey(any(), any()) }
        coVerify(exactly = 0) { assurance.execute(protected, "token") }
    }

    @Test
    fun `a delayed hosted callback cannot finish a later attempt for the same operation`() = runTest(mainDispatcherRule.dispatcher) {
        stubInitialLoad(profile = profile(withPasskey = true))
        val protected = ProtectedAccountAction.UnlinkIdentity("identity")
        val browser = IdentityLinkResult.HostedProvider("passkey_identity_linking", "https://chat.example.test/verify", "2099-01-01")
        coEvery { assurance.execute(protected, null) } throws GaiaServiceException(403, "assurance_required", "Verify.")
        coEvery { assurance.execute(protected, "second") } returns ProtectedAccountResult(message = "Done.")
        coEvery { repository.startHostedPasskey(any(), any()) } returnsMany listOf(
            HostedPasskeyAction("first", browser, 1),
            HostedPasskeyAction("second", browser, 2),
        )
        val model = viewModel("https://api.example.test")
        advanceUntilIdle()
        model.onAction(AccountAction.UnlinkIdentity("identity"))
        advanceUntilIdle()
        repeat(2) { index ->
            model.onAction(AccountAction.BeginPasskeyVerification)
            advanceUntilIdle()
            model.onAction(AccountAction.ExternalLinkOpened)
            if (index == 0) model.onAction(AccountAction.ExternalReturn())
            advanceUntilIdle()
        }
        val old = NativeExternalReturn(
            1, NativeExternalFlow.ACCOUNT_ACCESS, browser.provider, NativeExternalStatus.SUCCESS, hostedAttemptId = 1,
        )
        model.onAction(AccountAction.ExternalReturn(old))
        advanceUntilIdle()
        assertTrue(model.state.value.awaitingExternalReturn)
        coVerify(exactly = 0) { assurance.execute(protected, "second") }

        model.onAction(AccountAction.ExternalReturn(old.copy(generation = 2, hostedAttemptId = 2)))
        advanceUntilIdle()
        assertFalse(model.state.value.awaitingExternalReturn)
        coVerify(exactly = 1) { assurance.execute(protected, "second") }
    }

    @Test
    fun `cancelled hosted verification ignores a late response and permits a new attempt`() = runTest(mainDispatcherRule.dispatcher) {
        stubInitialLoad(profile = profile(withPasskey = true))
        val protected = ProtectedAccountAction.UnlinkIdentity("identity")
        coEvery { assurance.execute(protected, null) } throws GaiaServiceException(403, "assurance_required", "Verify.")
        val browser =
            IdentityLinkResult.HostedProvider(
                "passkey_identity_linking",
                "https://chat.example.test/account-access",
                "2099-01-01T00:00:00Z",
            )
        val request = HostedPasskeyAction("token", browser, 1)
        val responses = mutableListOf<Continuation<HostedPasskeyAction>>()
        coEvery { repository.startHostedPasskey(any(), any()) } coAnswers {
            suspendCoroutine { responses.add(it) }
        }
        val model = viewModel("https://api.example.test")
        advanceUntilIdle()

        fun beginVerification() {
            model.onAction(AccountAction.UnlinkIdentity("identity"))
            advanceUntilIdle()
            model.onAction(AccountAction.BeginPasskeyVerification)
            advanceUntilIdle()
        }

        beginVerification()
        model.onAction(AccountAction.CancelPasskeyVerification)
        assertFalse(model.state.value.busy)
        beginVerification()
        responses.first().resumeWith(Result.success(request))
        advanceUntilIdle()
        assertNull(model.state.value.pendingIdentityLink)
        assertTrue(model.state.value.busy)

        responses.last().resumeWith(Result.success(request))
        advanceUntilIdle()
        assertEquals(browser, model.state.value.pendingIdentityLink)
        model.onAction(AccountAction.ExternalLinkOpened)
        model.onAction(AccountAction.CancelPasskeyVerification)
        val callback = NativeExternalReturn(
            1, NativeExternalFlow.ACCOUNT_ACCESS, browser.provider, NativeExternalStatus.SUCCESS, hostedAttemptId = 1,
        )
        model.onAction(AccountAction.ExternalReturn(callback))
        advanceUntilIdle()
        assertFalse(model.state.value.awaitingExternalReturn)
        assertFalse(model.state.value.requiresPasskeyVerification)
        coVerify(exactly = 0) { assurance.execute(protected, "token") }
    }

    @Test
    fun `passkey enrollment exposes the credential manager challenge`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad()
            val challenge =
                PasskeyChallenge(
                    challengeToken = "enrollment-challenge",
                    expiresAt = "2026-08-23T12:05:00Z",
                    requestJson = "{\"rp\":{}}",
                )
            coEvery { repository.startPasskeyEnrollment("Phone") } returns challenge
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.onAction(AccountAction.StartPasskey("Phone"))
            advanceUntilIdle()

            assertEquals(challenge, viewModel.state.value.passkeyRequest)
            assertFalse(viewModel.state.value.busy)
        }

    @Test
    fun `totp completion keeps recovery codes transiently available`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad()
            val enrollment =
                TotpEnrollment(
                    challengeToken = "totp-challenge",
                    secret = "secret",
                    issuer = "GAIA",
                    accountName = "owner@example.test",
                    otpauthUri = "otpauth://totp/GAIA",
                )
            coEvery { securityRepository.startTotpEnrollment() } returns enrollment
            coEvery {
                securityRepository.completeTotpEnrollment("totp-challenge", "123456")
            } returns listOf("recovery-one", "recovery-two")
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.onAction(AccountAction.StartTotp)
            advanceUntilIdle()
            assertEquals(enrollment, viewModel.state.value.totpEnrollment)

            viewModel.onAction(AccountAction.CompleteTotp("123456"))
            advanceUntilIdle()

            assertNull(viewModel.state.value.totpEnrollment)
            assertEquals(listOf("recovery-one", "recovery-two"), viewModel.state.value.recoveryCodes)
            assertEquals("Authenticator app enabled.", viewModel.state.value.message)
        }

    @Test
    fun `session revocation reloads the authoritative session list`() =
        runTest(mainDispatcherRule.dispatcher) {
            stubInitialLoad()
            coEvery { sessionRepository.revokeSession("session") } returns Unit
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.onAction(AccountAction.RevokeSession("session"))
            advanceUntilIdle()

            coVerify(exactly = 1) { sessionRepository.revokeSession("session") }
            coVerify(exactly = 2) { sessionRepository.sessions() }
            assertEquals("Session revoked.", viewModel.state.value.message)
            assertFalse(viewModel.state.value.busy)
        }

    private fun viewModel(confirmedIssuer: String? = null) =
        AccountViewModel(
            repository = repository,
            securityRepository = securityRepository,
            sessionRepository = sessionRepository,
            assurance = assurance,
            configuration =
                EnvironmentConfiguration(
                    name = "test",
                    confirmedIssuer = confirmedIssuer,
                    apiBaseUrl = "https://api.example.test/v1/",
                    webBaseUrl = "https://chat.example.test/",
                    oauthClientId = "gaia-android",
                    oauthCallbackUrl = "https://chat.example.test/oauth/native/android/callback",
                    accountAccessCallbackUrl = "https://chat.example.test/account-access/native/android/callback",
                    integrationCallbackUrl = "https://chat.example.test/integrations/native/android/callback",
                ),
        )

    @Test fun `display name is trimmed before save and refreshed from the server`() =
        runTest {
            val updated = profile().copy(displayName = "New name")
            stubInitialLoad()
            coEvery { repository.profile() } returnsMany listOf(profile(), updated)
            coEvery { repository.updateProfileName("New name") } returns updated
            val model = viewModel()
            advanceUntilIdle()
            model.onAction(AccountAction.UpdateName("   "))
            model.onAction(AccountAction.UpdateName("  New name  "))
            advanceUntilIdle()
            assertEquals(
                "New name",
                model.state.value.profile
                    ?.displayName,
            )
            coVerify(exactly = 1) { repository.updateProfileName(any()) }
        }

    private fun stubInitialLoad(
        profile: AccountProfile = profile(),
        capabilities: AccountAccessCapabilities? = null,
    ) {
        coEvery { repository.profile() } returns profile
        if (capabilities == null) {
            coEvery { repository.capabilities() } throws IllegalStateException("Capabilities unavailable")
        } else {
            coEvery { repository.capabilities() } returns capabilities
        }
        coEvery { sessionRepository.sessions() } returns emptyList()
        coEvery { securityRepository.totpStatus() } throws IllegalStateException("TOTP unavailable")
        coEvery { securityRepository.accountEmailChange() } throws IllegalStateException("Email change unavailable")
    }

    private fun capabilities() =
        AccountAccessCapabilities(
            emailEnabled = true,
            passkeyEnabled = true,
            microsoftEnabled = true,
            appleEnabled = true,
            googleEnabled = true,
            accountEmailChangeEnabled = true,
            googleServerClientId = "google-client.apps.googleusercontent.com",
        )

    private fun profile(
        withPasskey: Boolean = false,
        identityProvider: String? = null,
    ) = AccountProfile(
        id = "owner",
        email = "owner@example.test",
        displayName = "Owner",
        identities =
            identityProvider
                ?.let { provider ->
                    listOf(
                        AccountIdentity(
                            id = "identity-$provider",
                            provider = provider,
                            email = "owner@example.test",
                            displayName = "Owner",
                            unlinkable = true,
                        ),
                    )
                }.orEmpty(),
        authenticators =
            if (withPasskey) {
                listOf(
                    AccountAuthenticator(
                        id = "passkey",
                        type = "webauthn",
                        provider = null,
                        nickname = "Phone",
                        authenticatorName = null,
                        transports = listOf("internal"),
                        backedUp = true,
                        createdAt = null,
                        lastUsedAt = null,
                    ),
                )
            } else {
                emptyList()
            },
    )
}
