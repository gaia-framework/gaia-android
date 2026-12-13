package com.gaiaframework.gaia.core.ui.companion

import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.BackgroundCompanion
import com.gaiaframework.gaia.core.model.ChatCompanion
import com.gaiaframework.gaia.core.model.CompanionPreferences
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.model.VoiceSessionState
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CompanionWorkTest {
    private val service = TestService()
    private val prefs = CompanionPreferences(text = ChatCompanion.Expressive, background = BackgroundCompanion.All)
    private val run = Run("run", "chat", RunStatus.RUNNING)
    private var motion = true

    private fun TestScope.controller(): CompanionController {
        val voice = mockk<VoiceSessions>()
        every { voice.state } returns MutableStateFlow(VoiceSessionState())
        every { voice.navigation } returns null
        val controller = CompanionController(service, voice, { error("Unexpected task lookup") }, backgroundScope) { motion }
        runCurrent()
        controller.change(prefs)
        return controller
    }

    @Test fun deletingAnApprovalOwnerDropsItsTaskAndKeepsTheUnrelatedRun() =
        runTest {
            val controller = controller()
            checkNotNull(controller.capture()).admit(run.copy(status = RunStatus.WAITING_FOR_APPROVAL), true)
            checkNotNull(controller.capture()).admit(run.copy(id = "other", conversationId = "other"), true)
            controller.forgetConversation(run.conversationId)
            val retained = controller.tasks.single()
            assertEquals("other", retained.run.id)
        }

    @Test fun delayedAdmissionDoesNotGrantPermissionToEarlierText() =
        runTest {
            val controller = controller()
            controller.conversations.attach("chat")
            for (initial in listOf(prefs.copy(text = ChatCompanion.Activity), prefs.copy(still = true), prefs.copy(personalize = true))) {
                controller.change(initial)
                val awaitingUpload = checkNotNull(controller.capture())
                controller.change(prefs)
                awaitingUpload.admit(run, true)
                controller.schedule(controller.tasks.single(), prefs, null) { error("Retroactive interpretation") }
            }
            motion = false
            val still = checkNotNull(controller.capture())
            motion = true
            still.admit(run, true)
            controller.schedule(controller.tasks.single(), prefs, null) { error("System animations were disabled") }
            assertTrue(service.requests.isEmpty())
            controller.change(prefs.copy(enabled = false))
            assertNull(controller.capture())
        }

    @Test fun revokedConsentAndAccountChangesInvalidatePendingWork() =
        runTest {
            val controller = controller()
            controller.conversations.attach("chat")
            val pending = checkNotNull(controller.capture())
            controller.change(prefs.copy(still = true))
            pending.admit(run, true)
            controller.change(prefs)
            controller.schedule(controller.tasks.single(), prefs, null) { error("Admitted while still") }
            checkNotNull(controller.capture()).admit(run, true)
            val dispatch = launch { controller.schedule(controller.tasks.single(), prefs, null) { error("Revoked") } }
            runCurrent()
            controller.change(prefs.copy(personalize = true))
            controller.change(prefs)
            dispatch.join()
            assertTrue(service.requests.isEmpty())
            val other = controller()
            val previous = checkNotNull(controller.capture())
            controller.release()
            previous.admit(run.copy(id = "new"), true)
            assertTrue(other.tasks.isEmpty())
            assertFalse(controller.tasks.any { it.run.id == "new" })
        }

    @Test fun onlyCurrentEligibleTextIsDirectedAndOnlyOnce() =
        runTest {
            val controller = controller()
            controller.conversations.attach("chat")
            checkNotNull(controller.capture()).admit(run, false)
            controller.schedule(controller.tasks.single(), prefs, null) { error("No submitted text") }
            checkNotNull(controller.capture()).admit(run, true)
            val work = controller.tasks.single()
            controller.schedule(work, prefs, null) {}
            controller.schedule(work, prefs, null) {}
            assertEquals(1, service.requests.size)
        }

    @Test fun toolReactionsAreCancelledWhenWorkPausesOrFinishes() =
        runTest {
            val controller = controller()
            controller.conversations.attach("chat")
            checkNotNull(controller.capture()).admit(run, true)
            controller.observe(run, true)
            val work = controller.tasks.single()
            assertEquals("tool", work.activity())
            val dispatch = launch { controller.schedule(work, prefs, "tool") { error("Stale activity") } }
            runCurrent()
            for (detail in listOf("waiting_for_budget", "waiting_for_recovery", "cancelling")) {
                val paused = run.copy(statusDetail = detail)
                controller.observe(paused, true)
                val current = controller.tasks.single()
                assertNull(current.activity())
                assertEquals("Pending", current.statusLabel(paused, "Pending"))
                assertTrue(current.stopped)
            }
            dispatch.join()
            assertTrue(service.requests.isEmpty())
            controller.observe(run, false)
            assertNull(controller.tasks.single().activity())
            controller.observe(run.copy(status = RunStatus.COMPLETED), true)
            assertNull(controller.tasks.single().activity())
        }

    @Test fun approvalsAndPausesOutrankNewerRunningWorkAndUnseenResultsStayAvailable() =
        runTest {
            val controller = controller()
            val important = prefs.copy(background = BackgroundCompanion.Important)
            val approval = run.copy(status = RunStatus.WAITING_FOR_APPROVAL)
            val other = approval.copy(id = "second", conversationId = "other")
            val paused = run.copy(id = "paused", conversationId = "paused", statusDetail = "waiting_for_recovery")
            val done = run.copy(id = "done", conversationId = "done", status = RunStatus.COMPLETED)
            val active = run.copy(id = "later", conversationId = "later")
            val time = System.currentTimeMillis()
            controller.tasks.addAll(
                listOf(Work(approval), Work(other), Work(paused), Work(done, ended = time), Work(active, started = time)),
            )
            controller.now = time + 30_000
            for (expected in listOf(approval, other, paused)) {
                val next = checkNotNull(controller.backgroundWork(prefs))
                assertEquals(expected, next.run)
                assertEquals(next, controller.backgroundWork(important))
                controller.dismiss(next)
            }
            val unseen = checkNotNull(controller.backgroundWork(prefs))
            assertEquals(done, unseen.run)
            assertFalse(unseen.expired(time + 3_600_000))
            assertTrue(unseen.expired(time + 7_200_000))
            controller.displayed(unseen, controller.now)
            controller.now += 6400
            assertEquals(done, controller.backgroundWork(prefs)?.run)
            controller.now += 200
            assertEquals(active, controller.backgroundWork(prefs)?.run)
            assertNull(controller.backgroundWork(important))
        }

    @Test fun pendingHumanInputSurvivesTheActiveWorkTimeoutUntilResolvedOrReleased() =
        runTest {
            val controller = controller()
            val approval = run.copy(status = RunStatus.WAITING_FOR_APPROVAL)
            controller.tasks.add(Work(approval, started = controller.now - 3_700_000))
            assertEquals(approval, controller.backgroundWork(prefs)?.run)
            val paused = run.copy(statusDetail = "waiting_for_budget")
            controller.observe(paused)
            assertEquals(paused, controller.backgroundWork(prefs)?.run)
            controller.observe(run)
            assertEquals(run, controller.backgroundWork(prefs)?.run)
            controller.release()
            assertTrue(controller.tasks.isEmpty())
        }
}
