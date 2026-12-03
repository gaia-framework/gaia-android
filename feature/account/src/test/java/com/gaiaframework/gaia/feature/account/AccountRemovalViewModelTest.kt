package com.gaiaframework.gaia.feature.account

import com.gaiaframework.gaia.core.domain.features.AccountRemovalRepository
import com.gaiaframework.gaia.core.domain.features.AccountRepository
import com.gaiaframework.gaia.core.domain.features.AccountSecurityRepository
import com.gaiaframework.gaia.core.model.AccountAccessCapabilities
import com.gaiaframework.gaia.core.model.AccountIdentity
import com.gaiaframework.gaia.core.model.AccountProfile
import com.gaiaframework.gaia.core.model.AccountRemovalMode
import com.gaiaframework.gaia.core.model.AccountVerification
import com.gaiaframework.gaia.core.model.DuplicateAccountSummary
import com.gaiaframework.gaia.core.model.FederatedAccountChallenge
import com.gaiaframework.gaia.core.model.PasskeyChallenge
import com.gaiaframework.gaia.core.model.PasskeyStepUpAction
import com.gaiaframework.gaia.core.model.TotpStatus
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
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
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccountRemovalViewModelTest {
    @get:Rule val main = MainDispatcherRule()
    private val removal = mockk<AccountRemovalRepository>()
    private val accounts = mockk<AccountRepository>()
    private val security = mockk<AccountSecurityRepository>()
    private val profile =
        AccountProfile(
            "fixture",
            "fixture@example.invalid",
            null,
            listOf(AccountIdentity("email", "email", "fixture@example.invalid", null, true)),
        )

    @Before fun setup() {
        every { removal.sessionGeneration() } returns 10L
        coEvery { accounts.profile() } returns profile
        coEvery { accounts.capabilities() } returns AccountAccessCapabilities(true, true, true, false, true, true)
        coEvery { security.totpStatus() } returns TotpStatus(true, true, 3)
        coEvery { removal.summary(10L) } returns DuplicateAccountSummary(2, 1, 0, 0)
        coEvery { removal.remove(any(), any(), any(), any()) } returns "2099-01-01T00:00:00Z"
        coEvery { removal.clearDeletedSession(any()) } returns Unit
    }

    @Test fun `passkey result is bound to duplicate cleanup and stale callbacks are ignored`() =
        runTest(main.dispatcher) {
            val challenge = PasskeyChallenge("challenge", "2099-01-01T00:00:00Z", "{}")
            coEvery { security.startPasskeyStepUp(PasskeyStepUpAction.DUPLICATE_RESOLUTION) } returns challenge
            coEvery { security.completePasskeyStepUp(PasskeyStepUpAction.DUPLICATE_RESOLUTION, "challenge", "assertion") } returns "proof"
            val vm = vm()
            vm.open(AccountRemovalMode.DUPLICATE)
            advanceUntilIdle()
            vm.beginPasskey()
            advanceUntilIdle()
            assertFalse(vm.state.value.ready)
            vm.completePasskey(challenge, "assertion")
            advanceUntilIdle()
            vm.completePasskey(challenge, "assertion")
            advanceUntilIdle()
            vm.submit("DELETE DUPLICATE ACCOUNT", "")
            advanceUntilIdle()
            coVerify(exactly = 1) { security.completePasskeyStepUp(any(), any(), any()) }
            coVerify(exactly = 1) { removal.remove(10L, AccountRemovalMode.DUPLICATE, any(), match { it.passkey == "proof" }) }
        }

    @Test fun `Google nonce and authorization stay together and closing discards late credentials`() =
        runTest(main.dispatcher) {
            coEvery { accounts.profile() } returns profile.copy(identities = listOf(AccountIdentity("g", "google", null, null, true)))
            coEvery { accounts.capabilities() } returns AccountAccessCapabilities(true, true, true, false, true, true, "client")
            val challenge = FederatedAccountChallenge("google", "authorization", "challenge", "2099-01-01T00:00:00Z", "nonce")
            coEvery { removal.startFederated(10L, "google") } returns challenge
            coEvery { removal.completeFederated(10L, challenge, "credential") } returns AccountVerification("proof", "2099-01-01T00:00:00Z")
            val vm = vm()
            vm.open(AccountRemovalMode.SCHEDULED)
            advanceUntilIdle()
            vm.beginFederated("google")
            advanceUntilIdle()
            val request = requireNotNull(vm.state.value.nativeRequest)
            assertEquals("nonce", request.challenge.nonce)
            vm.completeFederated(request, "credential")
            advanceUntilIdle()
            assertTrue(vm.state.value.verified)
            vm.close()
            vm.completeFederated(request, "credential")
            advanceUntilIdle()
            coVerify(exactly = 1) { removal.completeFederated(any(), any(), any()) }
            assertFalse(vm.state.value.verified)
        }

    @Test fun `password accounts cannot start federated deletion verification`() =
        runTest(main.dispatcher) {
            coEvery { accounts.profile() } returns
                profile.copy(
                    identities =
                        profile.identities +
                            listOf(
                                AccountIdentity("g", "google", null, null, true),
                                AccountIdentity("m", "msentra", null, null, true),
                            ),
                )
            val vm = vm()
            for (mode in AccountRemovalMode.entries) {
                vm.open(mode)
                advanceUntilIdle()
                assertTrue(vm.state.value.hasPassword)
                assertTrue(
                    vm.state.value.federatedProviders
                        .isEmpty(),
                )
                vm.beginFederated("google")
                vm.beginFederated("msentra")
                advanceUntilIdle()
                assertNull(vm.state.value.nativeRequest)
                vm.submit(mode.confirmation, "password")
                advanceUntilIdle()
                coVerify(exactly = 1) { removal.remove(10L, mode, mode.confirmation, match { it.password == "password" }) }
            }
            coVerify(exactly = 0) { removal.startFederated(any(), any()) }
        }

    @Test fun `owner restriction explains both flows without loading summary or accepting proof`() =
        runTest(main.dispatcher) {
            coEvery { accounts.profile() } returns profile.copy(role = "owner")
            val vm = vm()
            for (mode in AccountRemovalMode.entries) {
                vm.open(mode)
                advanceUntilIdle()
                assertNotNull(vm.state.value.blockedReason)
                assertFalse(vm.state.value.ready)
                vm.verifyTotp("123456")
                vm.submit(mode.confirmation, "password")
                advanceUntilIdle()
            }
            coVerify(exactly = 0) { removal.summary(any()) }
            coVerify(exactly = 0) { removal.remove(any(), any(), any(), any()) }
            coVerify(exactly = 0) { removal.verifyTotp(any(), any(), any()) }
        }

    private fun vm() = AccountRemovalViewModel(removal, accounts, security)

    @Test fun `wrong confirmation or empty proof never deletes`() =
        runTest(main.dispatcher) {
            val vm = vm()
            vm.open(AccountRemovalMode.SCHEDULED)
            advanceUntilIdle()
            vm.submit("DELETE", "password")
            vm.submit("DELETE MY ACCOUNT", "")
            advanceUntilIdle()
            coVerify(exactly = 0) { removal.remove(any(), any(), any(), any()) }
            assertNotNull(vm.state.value.error)
        }

    @Test fun `schedule uses exact password and clears only successful session`() =
        runTest(main.dispatcher) {
            val vm = vm()
            vm.open(AccountRemovalMode.SCHEDULED)
            advanceUntilIdle()
            vm.submit("DELETE MY ACCOUNT", " exact password ")
            advanceUntilIdle()
            coVerify(exactly = 1) {
                removal.remove(
                    10L,
                    AccountRemovalMode.SCHEDULED,
                    "DELETE MY ACCOUNT",
                    match { it.password == " exact password " },
                )
            }
            coVerify(exactly = 1) { removal.clearDeletedSession(10L) }
            assertTrue(vm.state.value.finished)
        }

    @Test fun `duplicate summary failure blocks deletion until reopened successfully`() =
        runTest(main.dispatcher) {
            coEvery { removal.summary(10L) } throws java.io.IOException("offline")
            val vm = vm()
            vm.open(AccountRemovalMode.DUPLICATE)
            advanceUntilIdle()
            vm.submit("DELETE DUPLICATE ACCOUNT", "password")
            advanceUntilIdle()
            coVerify(exactly = 0) { removal.remove(any(), any(), any(), any()) }
            coEvery { removal.summary(10L) } returns DuplicateAccountSummary(2, 0, 0, 0)
            vm.open(AccountRemovalMode.DUPLICATE)
            advanceUntilIdle()
            vm.submit("DELETE DUPLICATE ACCOUNT", "password")
            advanceUntilIdle()
            coVerify(exactly = 1) { removal.remove(10L, AccountRemovalMode.DUPLICATE, "DELETE DUPLICATE ACCOUNT", any()) }
        }

    @Test fun `double tap and dismiss cannot replay an in flight deletion`() =
        runTest(main.dispatcher) {
            val pending = CompletableDeferred<String?>()
            coEvery { removal.remove(any(), any(), any(), any()) } coAnswers { pending.await() }
            val vm = vm()
            vm.open(AccountRemovalMode.SCHEDULED)
            advanceUntilIdle()
            vm.submit("DELETE MY ACCOUNT", "password")
            runCurrent()
            vm.submit("DELETE MY ACCOUNT", "password")
            vm.close()
            assertTrue(vm.state.value.submitting)
            pending.complete("2099-01-01T00:00:00Z")
            advanceUntilIdle()
            coVerify(exactly = 1) { removal.remove(any(), any(), any(), any()) }
        }

    @Test fun `ambiguous network failure does not retry or sign out`() =
        runTest(main.dispatcher) {
            coEvery { removal.remove(any(), any(), any(), any()) } throws java.io.IOException("lost response")
            val vm = vm()
            vm.open(AccountRemovalMode.SCHEDULED)
            advanceUntilIdle()
            vm.submit("DELETE MY ACCOUNT", "password")
            advanceUntilIdle()
            coVerify(exactly = 1) { removal.remove(any(), any(), any(), any()) }
            coVerify(exactly = 0) { removal.clearDeletedSession(any()) }
            assertFalse(vm.state.value.verified)
            assertTrue(
                vm.state.value.error
                    .orEmpty()
                    .contains("could not confirm"),
            )
        }

    @Test fun `session change and different account prevent deletion`() =
        runTest(main.dispatcher) {
            val vm = vm()
            vm.open(AccountRemovalMode.SCHEDULED)
            advanceUntilIdle()
            every { removal.sessionGeneration() } returns 11L
            vm.submit("DELETE MY ACCOUNT", "password")
            advanceUntilIdle()
            coVerify(exactly = 0) { removal.remove(any(), any(), any(), any()) }
            every { removal.sessionGeneration() } returns 10L
            coEvery { accounts.profile() } returns profile.copy(id = "different")
            vm.submit("DELETE MY ACCOUNT", "password")
            advanceUntilIdle()
            coVerify(exactly = 0) { removal.remove(any(), any(), any(), any()) }
        }

    @Test fun `totp is scoped to action and discarded when changing removal mode`() =
        runTest(main.dispatcher) {
            coEvery {
                removal.verifyTotp(
                    10L,
                    AccountRemovalMode.SCHEDULED,
                    "123456",
                )
            } returns
                AccountVerification(
                    "proof",
                    "2099-01-01T00:00:00Z",
                )
            val vm = vm()
            vm.open(AccountRemovalMode.SCHEDULED)
            advanceUntilIdle()
            vm.verifyTotp("123456")
            advanceUntilIdle()
            assertTrue(vm.state.value.verified)
            vm.open(AccountRemovalMode.DUPLICATE)
            advanceUntilIdle()
            assertFalse(vm.state.value.verified)
            vm.submit("DELETE DUPLICATE ACCOUNT", "")
            advanceUntilIdle()
            coVerify(exactly = 0) { removal.remove(any(), any(), any(), any()) }
        }

    @Test fun `expired proof requires another verification`() =
        runTest(main.dispatcher) {
            coEvery { removal.verifyTotp(any(), any(), any()) } returns AccountVerification("expired", "2000-01-01T00:00:00Z")
            val vm = vm()
            vm.open(AccountRemovalMode.SCHEDULED)
            advanceUntilIdle()
            vm.verifyTotp("123456")
            advanceUntilIdle()
            vm.submit("DELETE MY ACCOUNT", "")
            advanceUntilIdle()
            coVerify(exactly = 0) { removal.remove(any(), any(), any(), any()) }
            assertFalse(vm.state.value.verified)
        }

    @Test fun `closing an unfinished load does not reopen the dialog`() =
        runTest(main.dispatcher) {
            val pending = CompletableDeferred<AccountProfile>()
            coEvery { accounts.profile() } coAnswers { pending.await() }
            val vm = vm()
            vm.open(AccountRemovalMode.SCHEDULED)
            runCurrent()
            vm.close()
            pending.complete(profile)
            advanceUntilIdle()
            assertNull(vm.state.value.mode)
            assertNull(vm.state.value.profile)
        }
}
