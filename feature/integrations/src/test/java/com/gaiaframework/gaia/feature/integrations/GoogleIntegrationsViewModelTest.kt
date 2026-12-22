package com.gaiaframework.gaia.feature.integrations

import com.gaiaframework.gaia.core.domain.features.GoogleIntegrationRepository
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.GoogleIntegrationAccount
import com.gaiaframework.gaia.core.model.GoogleIntegrationAccounts
import com.gaiaframework.gaia.core.model.GoogleIntegrationStart
import com.gaiaframework.gaia.core.model.GoogleIntegrationTransaction
import com.gaiaframework.gaia.core.model.IntegrationCalendar
import com.gaiaframework.gaia.core.model.NativeExternalFlow
import com.gaiaframework.gaia.core.model.NativeExternalReturn
import com.gaiaframework.gaia.core.model.NativeExternalStatus
import com.gaiaframework.gaia.core.testing.MainDispatcherRule
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GoogleIntegrationsViewModelTest {
    @get:Rule val dispatcher = MainDispatcherRule()
    private val repository = mockk<GoogleIntegrationRepository>()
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
    fun `google starts with no permissions and rejects uncorrelated callbacks`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts()
            val vm = createViewModel()
            advanceUntilIdle()
            assertTrue(
                vm.state.value.selected
                    .isEmpty(),
            )
            vm.connect()
            advanceUntilIdle()
            coVerify(exactly = 0) { repository.start(any(), any(), any()) }
            start(vm)
            advanceUntilIdle()
            vm.externalReturn(callback("unrelated"))
            advanceUntilIdle()
            coVerify(exactly = 0) { repository.transaction(any()) }
            assertNull(vm.state.value.message)
        }

    @Test
    fun `callback success cannot override canonical pending or absent account`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts()
            val vm = createViewModel()
            advanceUntilIdle()
            start(vm)
            advanceUntilIdle()
            coEvery { repository.transaction("txn") } returns GoogleIntegrationTransaction("txn", "google", "pending")
            vm.externalReturn(callback("txn"))
            advanceUntilIdle()
            assertEquals("txn", vm.state.value.pendingTransaction)
            assertTrue(
                vm.state.value.message
                    .orEmpty()
                    .contains("pending"),
            )
            coEvery { repository.transaction("txn") } returns GoogleIntegrationTransaction("txn", "google", "connected", "missing")
            vm.externalReturn(callback("txn").copy(generation = 2))
            advanceUntilIdle()
            assertNull(vm.state.value.message)
            assertTrue(vm.state.value.error != null)
        }

    @Test
    fun `canonical permissions reload and cancellation blocks callback replay`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts()
            val vm = createViewModel()
            advanceUntilIdle()
            start(vm)
            advanceUntilIdle()
            val account =
                GoogleIntegrationAccount(
                    "one",
                    "one@example.test",
                    grantedCapabilities = listOf("gmail.read"),
                    enabledCapabilities = listOf("gmail.read", "gmail.send"),
                )
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(account))
            coEvery { repository.transaction("txn") } returns GoogleIntegrationTransaction("txn", "google", "connected", "one")
            vm.externalReturn(callback("txn"))
            advanceUntilIdle()
            assertEquals(
                listOf("gmail.send"),
                vm.state.value.accounts.accounts
                    .single()
                    .missingCapabilities,
            )
            assertNull(vm.state.value.pendingTransaction)
            assertEquals("Google account connected.", vm.state.value.message)
            vm.cancel()
            advanceUntilIdle()
            vm.externalReturn(callback("txn").copy(generation = 2))
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.transaction("txn") }
        }

    @Test
    fun `account toggles save disabled access before reconnect and callback does not restore it`() =
        runTest(dispatcher.dispatcher) {
            var account =
                GoogleIntegrationAccount(
                    "one",
                    "one@example.test",
                    grantedCapabilities = listOf("gmail.read", "gmail.send"),
                    enabledCapabilities = listOf("gmail.read", "gmail.send"),
                )
            coEvery { repository.accounts() } coAnswers { GoogleIntegrationAccounts(listOf(account)) }
            coEvery { repository.capabilities("one", any()) } coAnswers {
                account = account.copy(enabledCapabilities = secondArg())
            }
            coEvery { repository.start(any(), any(), "one") } returns GoogleIntegrationStart("txn", "https://accounts.google.com/authorize")
            val vm = createViewModel()
            advanceUntilIdle()

            vm.capabilities(
                vm.state.value.accounts.accounts
                    .single(),
                "gmail.send",
                false,
            )
            advanceUntilIdle()
            vm.capabilities(
                vm.state.value.accounts.accounts
                    .single(),
                "drive.read",
                true,
            )
            advanceUntilIdle()
            vm.connect(
                vm.state.value.accounts.accounts
                    .single(),
            )
            advanceUntilIdle()

            coVerifyOrder {
                repository.capabilities("one", listOf("gmail.read"))
                repository.capabilities("one", listOf("gmail.read", "drive.read"))
                repository.start(listOf("gmail.read", "drive.read"), configuration.integrationCallbackUrl, "one")
            }
            account = account.copy(grantedCapabilities = listOf("gmail.read", "gmail.send", "drive.read"))
            coEvery { repository.transaction("txn") } returns GoogleIntegrationTransaction("txn", "google", "connected", "one")
            vm.externalReturn(callback("txn"))
            advanceUntilIdle()
            assertEquals(
                listOf("gmail.read", "drive.read"),
                vm.state.value.accounts.accounts
                    .single()
                    .enabledCapabilities,
            )
        }

    @Test
    fun `in flight and failed capability saves cannot open consent`() =
        runTest(dispatcher.dispatcher) {
            val account = GoogleIntegrationAccount("one", "one@example.test", enabledCapabilities = listOf("gmail.read", "gmail.send"))
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(account))
            val save = CompletableDeferred<Unit>()
            coEvery { repository.capabilities("one", listOf("gmail.read")) } coAnswers { save.await() }
            val vm = createViewModel()
            advanceUntilIdle()

            vm.capabilities(account, "gmail.send", false)
            runCurrent()
            vm.connect(account)
            save.completeExceptionally(IllegalStateException("Save failed"))
            advanceUntilIdle()

            coVerify(exactly = 0) { repository.start(any(), any(), any()) }
            assertTrue(vm.state.value.error != null)
            assertEquals(
                account.enabledCapabilities,
                vm.state.value.accounts.accounts
                    .single()
                    .enabledCapabilities,
            )
            assertNull(vm.state.value.pendingUrl)
            assertNull(vm.state.value.pendingTransaction)
        }

    @Test
    fun `pending revocation blocks account mutations but permits retry disconnect`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts()
            coEvery { repository.disconnect("one") } returns Unit
            val vm = createViewModel()
            advanceUntilIdle()
            val account =
                GoogleIntegrationAccount(
                    "one",
                    "one@example.test",
                    enabledCapabilities = listOf("gmail.read"),
                    revocationPending = true,
                )
            vm.connect(account)
            vm.capabilities(account, "gmail.send", true)
            vm.default(account, "gmail")
            advanceUntilIdle()
            coVerify(exactly = 0) { repository.start(any(), any(), any()) }
            coVerify(exactly = 0) { repository.capabilities(any(), any()) }
            coVerify(exactly = 0) { repository.default(any(), any()) }
            vm.disconnect(account)
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.disconnect("one") }
        }

    @Test
    fun `callback arriving during account mutation is verified after the active operation`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts()
            val vm = createViewModel()
            advanceUntilIdle()
            start(vm)
            advanceUntilIdle()
            val refresh = CompletableDeferred<GoogleIntegrationAccounts>()
            coEvery { repository.accounts() } coAnswers { refresh.await() }
            coEvery { repository.default("gmail", "one") } returns Unit
            vm.default(GoogleIntegrationAccount("one", "one@example.test"), "gmail")
            runCurrent()
            vm.externalReturn(callback("txn"))
            runCurrent()
            coVerify(exactly = 0) { repository.transaction("txn") }
            val account = GoogleIntegrationAccount("one", "one@example.test")
            coEvery { repository.transaction("txn") } returns GoogleIntegrationTransaction("txn", "google", "connected", "one")
            refresh.complete(GoogleIntegrationAccounts(listOf(account)))
            advanceUntilIdle()
            assertNull(vm.state.value.pendingTransaction)
            assertEquals("Google account connected.", vm.state.value.message)
            coVerify(exactly = 1) { repository.transaction("txn") }
        }

    @Test
    fun `refresh retries a pending transaction and reconciles its canonical account`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts()
            val vm = createViewModel()
            advanceUntilIdle()
            start(vm)
            advanceUntilIdle()
            coEvery { repository.transaction("txn") } returns GoogleIntegrationTransaction("txn", "google", "pending")
            vm.externalReturn(callback("txn"))
            advanceUntilIdle()
            val account = GoogleIntegrationAccount("one", "one@example.test")
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(account))
            coEvery { repository.transaction("txn") } returns GoogleIntegrationTransaction("txn", "google", "connected", "one")
            vm.refresh()
            advanceUntilIdle()
            assertNull(vm.state.value.pendingTransaction)
            assertEquals("Google account connected.", vm.state.value.message)
            coVerify(exactly = 2) { repository.transaction("txn") }
        }

    @Test
    fun `cancel during transaction verification cannot revive the connection`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts()
            val vm = createViewModel()
            advanceUntilIdle()
            start(vm)
            advanceUntilIdle()
            val transaction = CompletableDeferred<GoogleIntegrationTransaction>()
            coEvery { repository.transaction("txn") } coAnswers { transaction.await() }
            vm.externalReturn(callback("txn"))
            runCurrent()
            vm.cancel()
            transaction.complete(GoogleIntegrationTransaction("txn", "google", "connected", "one"))
            advanceUntilIdle()
            assertNull(vm.state.value.pendingTransaction)
            assertEquals("Google connection cancelled.", vm.state.value.message)
        }

    @Test
    fun `unavailable authorization keeps canonical accounts and disconnect accessible`() =
        runTest(dispatcher.dispatcher) {
            val account = GoogleIntegrationAccount("one", "one@example.test", enabledCapabilities = listOf("gmail.read"))
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(account))
            coEvery { repository.disconnect("one") } returns Unit
            val vm = createViewModel()
            advanceUntilIdle()
            vm.select("gmail.read", true)
            vm.connect(authorizationAvailable = false)
            vm.connect(account, authorizationAvailable = false)
            vm.disconnect(account)
            advanceUntilIdle()
            assertEquals(listOf(account), vm.state.value.accounts.accounts)
            coVerify(exactly = 0) { repository.start(any(), any(), any()) }
            coVerify(exactly = 1) { repository.disconnect("one") }
        }

    @Test
    fun `resume and explicit callback coalesce in either arrival order without losing success`() =
        runTest(dispatcher.dispatcher) {
            for (callbackFirst in listOf(true, false)) {
                clearMocks(repository, answers = false)
                coEvery { repository.accounts() } returns GoogleIntegrationAccounts()
                val vm = createViewModel()
                advanceUntilIdle()
                start(vm)
                advanceUntilIdle()
                val transaction = CompletableDeferred<GoogleIntegrationTransaction>()
                coEvery { repository.transaction("txn") } coAnswers { transaction.await() }
                vm.externalReturn(if (callbackFirst) callback("txn") else null)
                runCurrent()
                vm.externalReturn(if (callbackFirst) null else callback("txn"))
                runCurrent()
                coEvery { repository.accounts() } returns
                    GoogleIntegrationAccounts(
                        listOf(GoogleIntegrationAccount("one", "one@example.test")),
                    )
                transaction.complete(GoogleIntegrationTransaction("txn", "google", "connected", "one"))
                advanceUntilIdle()
                vm.externalReturn(callback("txn").copy(generation = 2))
                vm.externalReturn(null)
                advanceUntilIdle()
                assertEquals("Google account connected.", vm.state.value.message)
                assertNull(vm.state.value.error)
                assertNull(vm.state.value.pendingTransaction)
                coVerify(exactly = 1) { repository.transaction("txn") }
            }
        }

    @Test
    fun `ending the session clears private state and late operations`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(GoogleIntegrationAccount("one", "one@example.test")))
            val vm = createViewModel()
            advanceUntilIdle()
            start(vm)
            advanceUntilIdle()
            val transaction = CompletableDeferred<GoogleIntegrationTransaction>()
            coEvery { repository.transaction("txn") } coAnswers { transaction.await() }
            vm.externalReturn(callback("txn"))
            runCurrent()
            vm.authenticatedSession(null)
            transaction.complete(GoogleIntegrationTransaction("txn", "google", "connected", "one"))
            advanceUntilIdle()
            assertEquals(GoogleIntegrationsState(), vm.state.value)
        }

    @Test
    fun `recreated authenticated host keeps pending consent but a new session starts empty`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts()
            val vm = createViewModel()
            advanceUntilIdle()
            start(vm)
            advanceUntilIdle()
            vm.authenticatedSession(1L)
            advanceUntilIdle()
            assertEquals("txn", vm.state.value.pendingTransaction)
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(GoogleIntegrationAccount("one", "one@example.test")))
            coEvery { repository.transaction("txn") } returns GoogleIntegrationTransaction("txn", "google", "connected", "one")
            vm.externalReturn(callback("txn"))
            advanceUntilIdle()
            assertEquals("Google account connected.", vm.state.value.message)
            vm.authenticatedSession(null)
            assertEquals(GoogleIntegrationsState(), vm.state.value)
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts()
            vm.authenticatedSession(1L)
            advanceUntilIdle()
            assertEquals(GoogleIntegrationsState(), vm.state.value)
        }

    @Test
    fun `failed consent start retains canonical saved permissions`() =
        runTest(dispatcher.dispatcher) {
            var account = GoogleIntegrationAccount("one", "one@example.test", enabledCapabilities = listOf("gmail.read"))
            coEvery { repository.accounts() } coAnswers { GoogleIntegrationAccounts(listOf(account)) }
            coEvery { repository.capabilities("one", any()) } coAnswers {
                account = account.copy(enabledCapabilities = secondArg())
            }
            coEvery { repository.start(any(), any(), "one") } throws IllegalStateException("Consent unavailable")
            val vm = createViewModel()
            advanceUntilIdle()

            vm.connect(account.copy(enabledCapabilities = listOf("gmail.read", "gmail.send")))
            advanceUntilIdle()

            assertEquals(
                listOf("gmail.read", "gmail.send"),
                vm.state.value.accounts.accounts
                    .single()
                    .enabledCapabilities,
            )
            assertTrue(vm.state.value.error != null)
            assertNull(vm.state.value.pendingUrl)
            assertNull(vm.state.value.pendingTransaction)
        }

    @Test
    fun `late calendar list cannot cross an authenticated session change`() =
        runTest(dispatcher.dispatcher) {
            val account = GoogleIntegrationAccount("one", "one@example.test")
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(account))
            val calendars = CompletableDeferred<List<IntegrationCalendar>>()
            coEvery { repository.calendars("one") } coAnswers { withContext(NonCancellable) { calendars.await() } }
            val vm = createViewModel()
            advanceUntilIdle()

            vm.loadCalendars(account)
            runCurrent()
            vm.authenticatedSession(null)
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts()
            vm.authenticatedSession(2L)
            calendars.complete(listOf(IntegrationCalendar("private", "Previous session calendar")))
            advanceUntilIdle()

            assertTrue(
                vm.state.value.calendars
                    .isEmpty(),
            )
            assertTrue(
                vm.state.value.accounts.accounts
                    .isEmpty(),
            )
        }

    private fun createViewModel() = GoogleIntegrationsViewModel(repository, configuration).also { it.authenticatedSession(1L) }

    @Test
    fun deskAccessIsExplicitWhenAddingOrRemovingTheLastPermissionDuringReconnect() =
        runTest(dispatcher.dispatcher) {
            val original = listOf("gmail.read")
            val extended = original + "contacts.read"
            val account = GoogleIntegrationAccount("one", "owner", enabledCapabilities = original)
            val updated = account.copy(enabledCapabilities = extended)
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(account))
            coEvery { repository.capabilities("one", any(), true) } returns Unit
            coEvery { repository.start(original, any(), "one") } returns GoogleIntegrationStart("txn", "https://auth.example.test")
            val vm = createViewModel()
            advanceUntilIdle()
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(updated))
            vm.saveCapabilities(account, extended.toSet())
            advanceUntilIdle()
            vm.connect(updated.copy(enabledCapabilities = original))
            advanceUntilIdle()
            coVerifyOrder {
                repository.capabilities("one", extended, true)
                repository.capabilities("one", original, true)
                repository.start(original, any(), "one")
            }
        }

    @Test
    fun `rapid capability changes cannot queue a stale replacement while save is busy`() =
        runTest(dispatcher.dispatcher) {
            val account = GoogleIntegrationAccount("one", "one@example.test", enabledCapabilities = listOf("gmail.read", "gmail.send"))
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(account))
            val saved = CompletableDeferred<Unit>()
            coEvery { repository.capabilities("one", listOf("gmail.send")) } coAnswers { saved.await() }
            val vm = createViewModel()
            advanceUntilIdle()
            vm.capabilities(account, "gmail.read", false)
            vm.capabilities(account, "gmail.send", false)
            runCurrent()
            saved.complete(Unit)
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.capabilities(any(), any()) }
            coVerify(exactly = 1) { repository.capabilities("one", listOf("gmail.send")) }
        }

    @Test
    fun `new pending consent accepts a lower callback generation after host recreation`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts()
            val vm = createViewModel()
            advanceUntilIdle()
            start(vm)
            advanceUntilIdle()
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(GoogleIntegrationAccount("one", "one@example.test")))
            coEvery { repository.transaction("txn") } returns GoogleIntegrationTransaction("txn", "google", "connected", "one")
            vm.externalReturn(callback("txn").copy(generation = 50))
            advanceUntilIdle()
            coEvery { repository.start(any(), any(), any()) } returns GoogleIntegrationStart("new", "https://accounts.google.com/authorize")
            vm.connect()
            advanceUntilIdle()
            coEvery { repository.transaction("new") } returns GoogleIntegrationTransaction("new", "google", "connected", "one")
            vm.externalReturn(callback("new"))
            advanceUntilIdle()
            assertNull(vm.state.value.pendingTransaction)
            assertEquals("Google account connected.", vm.state.value.message)
            coVerify(exactly = 1) { repository.transaction("new") }
        }

    @Test
    fun `callback during stale pending or failed verification requests one follow up`() =
        runTest(dispatcher.dispatcher) {
            for (failFirst in listOf(false, true)) {
                clearMocks(repository, answers = false)
                coEvery { repository.accounts() } returns GoogleIntegrationAccounts()
                val vm = createViewModel()
                advanceUntilIdle()
                start(vm)
                advanceUntilIdle()
                coEvery { repository.accounts() } returns
                    GoogleIntegrationAccounts(
                        listOf(GoogleIntegrationAccount("one", "one@example.test")),
                    )
                val first = CompletableDeferred<GoogleIntegrationTransaction>()
                var requests = 0
                coEvery { repository.transaction("txn") } coAnswers {
                    requests += 1
                    if (requests == 1) first.await() else GoogleIntegrationTransaction("txn", "google", "connected", "one")
                }
                vm.externalReturn(null)
                runCurrent()
                vm.externalReturn(callback("txn"))
                runCurrent()
                if (failFirst) {
                    first.completeExceptionally(IllegalStateException("temporary"))
                } else {
                    first.complete(GoogleIntegrationTransaction("txn", "google", "pending"))
                }
                advanceUntilIdle()
                assertNull(vm.state.value.pendingTransaction)
                assertNull(vm.state.value.error)
                assertEquals("Google account connected.", vm.state.value.message)
                coVerify(exactly = 2) { repository.transaction("txn") }
            }
        }

    @Test
    fun `coalesced pending to failed verification clears the stale pending notice`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts()
            val vm = createViewModel()
            advanceUntilIdle()
            start(vm)
            advanceUntilIdle()
            val first = CompletableDeferred<GoogleIntegrationTransaction>()
            var requests = 0
            coEvery { repository.transaction("txn") } coAnswers {
                requests += 1
                if (requests == 1) first.await() else GoogleIntegrationTransaction("txn", "google", "failed")
            }
            vm.externalReturn(null)
            runCurrent()
            vm.externalReturn(callback("txn"))
            runCurrent()
            first.complete(GoogleIntegrationTransaction("txn", "google", "pending"))
            advanceUntilIdle()
            assertNull(vm.state.value.pendingTransaction)
            assertNull(vm.state.value.message)
            assertTrue(
                vm.state.value.error
                    .orEmpty()
                    .contains("failed"),
            )
            coVerify(exactly = 2) { repository.transaction("txn") }
        }

    @Test
    fun `failed disconnect reloads pending provider revocation`() =
        runTest(dispatcher.dispatcher) {
            val account = GoogleIntegrationAccount("one", "one@example.test", enabledCapabilities = listOf("gmail.read"))
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(account))
            coEvery { repository.disconnect("one") } throws IllegalStateException("temporary")
            val vm = createViewModel()
            advanceUntilIdle()
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(account.copy(revocationPending = true)))
            vm.disconnect(account)
            advanceUntilIdle()
            assertTrue(
                vm.state.value.accounts.accounts
                    .single()
                    .revocationPending,
            )
            assertTrue(vm.state.value.error != null)
            assertNull(vm.state.value.message)
        }

    @Test
    fun `switching signed in owner rejects late old session completion`() =
        runTest(dispatcher.dispatcher) {
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(GoogleIntegrationAccount("one", "one@example.test")))
            val vm = createViewModel()
            advanceUntilIdle()
            start(vm)
            advanceUntilIdle()
            val transaction = CompletableDeferred<GoogleIntegrationTransaction>()
            coEvery { repository.transaction("txn") } coAnswers { withContext(NonCancellable) { transaction.await() } }
            vm.externalReturn(callback("txn"))
            runCurrent()
            val replacement = GoogleIntegrationAccount("two", "two@example.test")
            coEvery { repository.accounts() } returns GoogleIntegrationAccounts(listOf(replacement))
            vm.authenticatedSession(2L)
            transaction.complete(GoogleIntegrationTransaction("txn", "google", "connected", "one"))
            advanceUntilIdle()
            assertEquals(listOf(replacement), vm.state.value.accounts.accounts)
            assertNull(vm.state.value.pendingTransaction)
            assertTrue(
                vm.state.value.selected
                    .isEmpty(),
            )
            assertNull(vm.state.value.message)
            assertNull(vm.state.value.error)
        }

    private fun start(vm: GoogleIntegrationsViewModel) {
        coEvery { repository.start(listOf("gmail.read"), configuration.integrationCallbackUrl, null) } returns
            GoogleIntegrationStart("txn", "https://accounts.google.com/authorize")
        vm.select("gmail.read", true)
        vm.connect()
    }

    private fun callback(txn: String) =
        NativeExternalReturn(
            1,
            NativeExternalFlow.INTEGRATION,
            "google",
            NativeExternalStatus.SUCCESS,
            integrationTxnId = txn,
        )
}
