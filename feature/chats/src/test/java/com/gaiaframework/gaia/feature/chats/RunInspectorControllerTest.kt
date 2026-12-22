package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.domain.chat.RunInspectionRepository
import com.gaiaframework.gaia.core.model.ConversationInspection
import com.gaiaframework.gaia.core.model.ExperienceCoverage
import com.gaiaframework.gaia.core.model.ExperienceSample
import com.gaiaframework.gaia.core.model.InspectionConfiguration
import com.gaiaframework.gaia.core.model.InspectionEvent
import com.gaiaframework.gaia.core.model.InspectionNode
import com.gaiaframework.gaia.core.model.InspectionTurn
import com.gaiaframework.gaia.core.model.RunContext
import com.gaiaframework.gaia.core.model.RunFeedback
import com.gaiaframework.gaia.core.model.RunInspection
import com.gaiaframework.gaia.core.model.RunOperation
import com.gaiaframework.gaia.core.model.RunUsage
import com.gaiaframework.gaia.core.model.RunVersions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RunInspectorControllerTest {
    @Test
    fun inspectionIsLazyAndFeedbackAndExportStayBoundToTheOwner() =
        runTest {
            val repository = Repository()
            val inspector = RunInspectorController(repository, backgroundScope)
            runCurrent()
            assertTrue(inspector.state.value.enabled)
            assertTrue(repository.reads.isEmpty())
            assertNull(inspector.experience)

            inspector.show("root")
            runCurrent()
            inspector.show("child")
            runCurrent()
            assertEquals(listOf("root", "child"), inspector.state.value.path)
            inspector.back()
            runCurrent()
            assertEquals(listOf("root", "child", "root"), repository.reads)
            val rating = RunFeedback("negative", "wrong_tool")
            inspector.rate(rating)
            runCurrent()
            inspector.rate(rating)
            runCurrent()
            assertEquals(listOf(rating), repository.feedback)
            assertEquals(
                rating,
                inspector.state.value.run
                    ?.feedback,
            )
            inspector.export()
            runCurrent()
            assertEquals("{}", inspector.takeExport(1))
            assertNull(inspector.takeExport(1))

            inspector.export()
            runCurrent()
            repository.sessions.value = 2L
            assertNull(inspector.takeExport(1))
            runCurrent()
            assertNull(inspector.state.value.current)
            assertNull(inspector.state.value.run)
        }

    @Test
    fun aLateResponseAfterAccountChangeCannotRestoreOldData() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val repository = Repository().apply { wait = gate }
            val inspector = RunInspectorController(repository, backgroundScope)
            runCurrent()
            inspector.show("run")
            runCurrent()
            assertTrue(inspector.state.value.busy)
            repository.sessions.value = null
            runCurrent()
            gate.complete(Unit)
            runCurrent()
            assertEquals(InspectionState(), inspector.state.value)
        }

    @Test
    fun unavailableConfigAndFailedRefreshNeverLeakExceptionDetails() =
        runTest {
            val repository = Repository().apply { unavailable = true }
            val inspector = RunInspectorController(repository, backgroundScope)
            runCurrent()
            assertFalse(inspector.state.value.enabled)
            inspector.show("run")
            assertTrue(repository.reads.isEmpty())
            repository.unavailable = false
            repository.sessions.value = 2L
            runCurrent()
            inspector.show("run")
            runCurrent()
            repository.unavailable = true
            inspector.refresh()
            runCurrent()
            assertEquals(
                "run",
                inspector.state.value.run
                    ?.runId,
            )
            assertEquals("Run details are unavailable. Try refreshing.", inspector.state.value.notice)
            assertFalse(response().copy(status = "running").canRate)
            assertFalse(response().copy(feedbackEnabled = false).canRate)
        }

    @Test
    fun concurrentApprovalWaitUsesAnIntervalUnionAndRejectsPartialData() {
        val first = InspectionEvent("approval", stamp(1), decidedAt = stamp(6))
        val second = InspectionEvent("approval", stamp(4), decidedAt = stamp(7))
        val run = response().copy(timeline = listOf(second, first))
        assertEquals(6000L, run.approvalWait())
        assertNull(run.copy(gaps = listOf("records_limited")).approvalWait())
        assertNull(run.copy(timeline = listOf(first.copy(decidedAt = null))).approvalWait())
        assertNull(run.copy(timeline = listOf(first.copy(decidedAt = stamp(0)))).approvalWait())
        assertNull(run.copy(completedAt = stamp(5)).approvalWait())
    }

    @Test
    fun unknownValuesAreNotZeroAndTimingBarsAreRelativeToTheRun() {
        assertEquals("—", response().usage.outputTokens.number())
        assertEquals("0", 0L.number())
        val sample = RunOperation("attempt", stamp(2), "returned", 2000.0)
        val scale = ExecutionScale(response(), listOf(sample))
        assertEquals(0.25f to 0.25f, scale.position(sample))
        assertNull(scale.position(sample.copy(durationMs = null)))
        assertNull(scale.position(sample.copy(at = "unavailable")))
    }

    @Test
    fun partialTreesShowOrphansAndCyclesOnce() {
        fun node(
            id: String,
            parent: String?,
        ) = InspectionNode(id, "completed", stamp(0), RunUsage(), parentRunId = parent)
        val rows = treeRows(listOf(node("child", "root"), node("root", null), node("other", "missing"), node("loop", "loop")))
        assertEquals(listOf("root", "child", "other", "loop"), rows.map { it.node.runId })
        assertEquals(listOf(0, 1, 0, 0), rows.map { it.depth })
    }

    @Test
    fun pagesAreLazyBoundedAndRetainedWhileInspectingARun() =
        runTest {
            val repository = Repository().apply { support = true }
            val inspector = RunInspectorController(repository, backgroundScope)
            runCurrent()
            assertTrue(repository.pages.isEmpty())
            inspector.conversation("chat")
            runCurrent()
            inspector.page(true)
            runCurrent()
            inspector.page(true)
            runCurrent()
            // The server echoed the cursor on page two. Do not follow a cycle.
            assertEquals(listOf(null, "cursor"), repository.pages)
            assertNull(
                inspector.state.value.conversation
                    ?.older,
            )
            inspector.show("run")
            runCurrent()
            assertEquals("Back to conversation", inspector.state.value.previous)
            inspector.back()
            assertTrue(inspector.state.value.overview)
            assertEquals(
                listOf("cursor"),
                inspector.state.value.conversation
                    ?.before,
            )
            inspector.page(false)
            runCurrent()
            assertEquals(listOf(null, "cursor", null), repository.pages)
            repository.otherId = "mismatched"
            inspector.page(true)
            runCurrent()
            assertEquals(
                "chat",
                inspector.state.value.conversation
                    ?.summary
                    ?.conversationId,
            )
            assertEquals("Conversation details are unavailable. Try refreshing.", inspector.state.value.notice)
        }

    @Test
    fun legacyServersHideConversationAndLatePagesCannotCrossAccounts() =
        runTest {
            val gate = CompletableDeferred<Unit>()
            val repository = Repository().apply { wait = gate }
            val inspector = RunInspectorController(repository, backgroundScope)
            runCurrent()
            inspector.conversation("chat")
            assertTrue(repository.pages.isEmpty())
            repository.support = true
            repository.sessions.value = 2L
            runCurrent()
            inspector.conversation("chat")
            runCurrent()
            repository.sessions.value = null
            runCurrent()
            gate.complete(Unit)
            runCurrent()
            assertEquals(InspectionState(), inspector.state.value)
        }

    @Test
    fun revisionsCompareOnlyAdjacentKnownValues() {
        val older = InspectionTurn("r", "completed", stamp(0), 0, 0, RunUsage(), model = "a", versions = RunVersions("1", "2"))
        val newer = older.copy(model = "b", versions = RunVersions("2", "2", "3", release = "  "))
        assertEquals(listOf("Model", "Instructions"), newer.changesSince(older))
        assertTrue(newer.changesSince(older.copy(model = null, versions = null)).isEmpty())
        assertTrue(newer.changesSince(null).isEmpty())
    }

    private class Repository : RunInspectionRepository {
        val reads = mutableListOf<String>()
        val feedback = mutableListOf<RunFeedback>()
        var wait: CompletableDeferred<Unit>? = null
        var unavailable = false
        override val sessions = MutableStateFlow<Long?>(1)

        override fun isCurrent(owner: Long) = sessions.value == owner

        override suspend fun configuration(owner: Long): InspectionConfiguration {
            check(!unavailable)
            return InspectionConfiguration(inspectionEnabled = true, conversationInspectionEnabled = support)
        }

        val pages = mutableListOf<String?>()
        var support = false
        var otherId: String? = null

        override suspend fun inspectConversation(
            owner: Long,
            conversationId: String,
            before: String?,
        ): ConversationInspection {
            pages.add(before)
            withContext(NonCancellable) { wait?.await() }
            check(!unavailable) { "private diagnostic" }
            return ConversationInspection(
                otherId ?: conversationId,
                emptyList(),
                RunUsage(),
                RunUsage(),
                emptyList(),
                0,
                0,
                0,
                false,
                "cursor",
            )
        }

        override suspend fun inspect(
            owner: Long,
            runId: String,
        ): RunInspection {
            reads.add(runId)
            withContext(NonCancellable) { wait?.await() }
            check(!unavailable) { "private diagnostic" }
            return response().copy(runId = runId)
        }

        override suspend fun feedback(
            owner: Long,
            runId: String,
            value: RunFeedback,
        ) {
            feedback.add(value)
        }

        override suspend fun sample(
            owner: Long,
            runId: String,
        ) = "{}"

        override suspend fun experience(
            owner: Long,
            samples: List<ExperienceSample>,
            coverage: List<ExperienceCoverage>,
        ) = Unit
    }
}

private fun stamp(seconds: Int) = "2026-01-01T00:00:0${seconds}Z"

private fun response() =
    RunInspection(
        "run",
        "completed",
        stamp(0),
        stamp(8),
        context = RunContext(),
        usage = RunUsage(),
        timeline = emptyList(),
        gaps = emptyList(),
        feedbackEnabled = true,
    )
