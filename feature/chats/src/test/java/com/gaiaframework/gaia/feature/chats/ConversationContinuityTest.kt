package com.gaiaframework.gaia.feature.chats

import androidx.lifecycle.SavedStateHandle
import com.gaiaframework.gaia.core.domain.chat.ConversationHistory
import com.gaiaframework.gaia.core.domain.chat.ConversationRepository
import com.gaiaframework.gaia.core.domain.chat.MessagePage
import com.gaiaframework.gaia.core.domain.chat.PageRequest
import com.gaiaframework.gaia.core.domain.chat.StalePage
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.ConversationSource
import com.gaiaframework.gaia.core.model.ConversationSummary
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.RunEvent
import com.gaiaframework.gaia.core.model.SourcePreview
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationContinuityTest {
    private val conversation =
        ConversationSummary(
            "chat",
            "Release",
            "model",
            null,
            null,
            true,
            100000,
            99999,
            null,
            null,
            fresh = false,
            messagePagingSupported = true,
            pinRevision = 0,
        )
    private val state =
        MutableStateFlow(
            ChatsUiState(
                conversations = listOf(conversation),
                selectedConversationId = "chat",
                showConversationList = false,
                fresh = false,
            ),
        )

    private fun row(sequence: Int) =
        ConversationMessage(
            "m$sequence",
            sequence.toLong(),
            "assistant",
            null,
            listOf(RunContent("text", text = "row $sequence")),
            null,
            "chat",
        )

    @Test fun pinsAreAnIndependentProjectionAndPartialOrOldResponsesCannotRevertThem() {
        val pin = conversation.copy(pinRevision = 4, pinnedAt = "2026-12-01T00:00:00Z")
        val other = pin.copy(id = "a", title = "Older release")
        val recent = conversation.copy(id = "recent", title = "Lunch")
        val values = listOf(recent, pin, other)
        val loaded = conversationListLoaded(state.value, values)
        val (pins, rest) = conversationGroups(loaded.conversations, "")
        assertEquals(listOf(other, pin), pins)
        assertEquals(listOf(recent), rest)
        assertEquals(values, loaded.conversations)
        assertEquals(listOf(other), conversationGroups(values, "Older").first)
        val partial = other.copy(pinRevision = null, pinnedAt = null, messagePagingSupported = null)
        assertEquals(other.copy(messagePagingSupported = null), partial.withKnownPin(other))
        val stale = conversationListLoaded(loaded, listOf(conversation, other))
        assertEquals(listOf(pin, other), stale.conversations)
        val newer = conversationListLoaded(stale, listOf(conversation.copy(pinRevision = 5)))
        assertNull(newer.conversations.single().pinnedAt)
    }

    @Test fun completeLegacyListRemovesThePinAndItsActionAfterServerRollback() {
        val pinned = conversation.copy(pinRevision = 7, pinnedAt = "2026-12-01T00:00:00Z")
        val legacy = conversation.copy(pinRevision = null, messagePagingSupported = null)
        val loaded = conversationListLoaded(state.value.copy(conversations = listOf(pinned)), listOf(legacy))
        assertEquals(legacy, loaded.conversations.single())
        assertTrue(conversationGroups(loaded.conversations, "").first.isEmpty())
    }

    @Test fun disablingPinsDuringAWriteRemovesTheActionEvenAfterALateResponse() =
        runTest {
            val repository = mockk<ConversationRepository>()
            val answer = CompletableDeferred<ConversationSummary>()
            coEvery { repository.pin("chat", true, 0) } coAnswers { answer.await() }
            state.pin(this, repository, ChatsAction.Pin("chat", 0, true))
            advanceUntilIdle()
            val disabled = conversation.copy(pinRevision = null)
            state.value = conversationListLoaded(state.value, listOf(disabled))
            assertEquals(disabled, state.value.conversations.single())
            answer.complete(conversation.copy(pinRevision = 1, pinnedAt = "2026-12-01T00:00:00Z"))
            advanceUntilIdle()
            assertEquals(disabled, state.value.conversations.single())
            assertTrue(state.value.pinning.isEmpty())
        }

    @Test fun lostPinResponseCanBeConfirmedWithoutRetryingTheWrite() =
        runTest {
            val repository = mockk<ConversationRepository>()
            coEvery { repository.pin("chat", true, 0) } throws java.io.IOException("Lost response")
            val confirmed = conversation.copy(pinRevision = 1, pinnedAt = "2026-12-01T00:00:00Z")
            coEvery { repository.conversation("chat") } returns confirmed
            state.pin(this, repository, ChatsAction.Pin("chat", 0, true))
            advanceUntilIdle()
            assertEquals(confirmed, state.value.conversations.single())
            assertTrue(state.value.pinning.isEmpty())
            assertNull(state.value.conversationListError)
            coVerify(exactly = 1) { repository.pin("chat", true, 0) }
        }

    @Test fun conflictRereadsOnceAndPreservesUnreadAndActivityOrder() =
        runTest {
            val repository = mockk<ConversationRepository>()
            val failed = CompletableDeferred<ConversationSummary>()
            coEvery { repository.pin("chat", true, 0) } coAnswers { failed.await() }
            coEvery { repository.conversation("chat") } returns conversation.copy(hasUnread = false, pinRevision = 2)
            repeat(2) { state.pin(this, repository, ChatsAction.Pin("chat", 0, true)) }
            assertEquals(setOf("chat"), state.value.pinning)
            failed.completeExceptionally(IllegalStateException("conflict"))
            advanceUntilIdle()
            assertTrue(state.value.pinning.isEmpty())
            assertEquals(conversation.copy(pinRevision = 2), state.value.conversations.single())
            assertTrue(state.value.conversationListError != null)
            coVerify(exactly = 1) { repository.pin(any(), any(), any()) }
            coVerify(exactly = 1) { repository.conversation("chat") }
        }

    @Test fun walkOneHundredThousandRowsWithBoundedRetentionAndStableKeys() {
        var window = TranscriptWindow()
        var count = 0
        for (last in 100000 downTo 50 step 50) {
            val page =
                MessagePage(
                    (last - 49..last).map(::row),
                    "$last".takeIf { last > 50 },
                    "newer".takeIf { last < 100000 },
                    100000,
                    last == 100000,
                )
            window = window.merge(page, TranscriptDirection.Older)
            val rows = window.rows(page, emptyList())
            assertTrue(rows.size <= 150)
            assertEquals(last - 49L, rows.first().sequence)
            assertEquals(rows.size, rows.distinctBy { it.id }.size)
            count += page.messages.size
        }
        assertEquals(100000, count)
        assertNull(window.older)
        val next = MessagePage((150..199).map(::row))
        val retained = window.merge(next, TranscriptDirection.Newer).rows(next, listOf(row(200).copy(sequence = null)))
        assertEquals(51L, retained.first().sequence)
        assertEquals("m200", retained.last().id)
        assertEquals(1, retained.count { it.id == "m150" })
    }

    @Test fun receiptsRequireVisibleContiguousRowsAndStaleCursorReanchors() =
        runTest {
            val repository = mockk<HistoryRepository>()
            val page = MessagePage(listOf(row(99999), row(100000)), "old", latest = 100000)
            coEvery { repository.page("chat", PageRequest()) } returns page
            coEvery { repository.page("chat", PageRequest(before = "old")) } throws StalePage()
            coEvery { repository.page("chat", PageRequest(around = "m99999")) } returns page
            coEvery { repository.markRead(any(), any()) } returns Unit
            var visible = false
            val history = ConversationContinuity(this, state, repository, { visible }, {}, { error(it) })
            history.refresh("chat")
            advanceUntilIdle()
            val seen = ChatsAction.Viewed("chat", setOf("m99999", "m100000"))
            history.viewed(seen)
            visible = true
            history.viewed(seen.copy(id = "other"))
            coVerify(exactly = 0) { repository.markRead(any(), any()) }
            history.viewed(seen)
            history.navigate(TranscriptDirection.Older)
            advanceUntilIdle()
            coVerify(exactly = 1) { repository.markRead("chat", 100000) }
            coVerify(exactly = 1) { repository.page("chat", PageRequest(around = "m99999")) }
            assertFalse(state.value.isLoadingMessages)
        }

    @Test fun freshCannotRequestPreviewAndGapsCannotAcknowledgeUnseenRows() =
        runTest {
            val repository = mockk<HistoryRepository>()
            val ref = ConversationSource("other", "source", "Release")
            state.value = state.value.copy(fresh = true, messages = listOf(row(100002).copy(conversationSources = listOf(ref))))
            val history = ConversationContinuity(this, state, repository, { true }, {}, { error(it) })
            history.preview(ref, "m100002")
            history.viewed(ChatsAction.Viewed("chat", setOf("m100002")))
            advanceUntilIdle()
            assertNull(state.value.preview)
            coVerify(exactly = 0) { repository.page(any(), any()) }
            coVerify(exactly = 0) { repository.markRead(any(), any()) }
        }

    @Test fun pendingTriggerSurvivesLoadingAnOlderWindowUntilCanonicalDelivery() =
        runTest {
            val repository = mockk<HistoryRepository>()
            val trigger = row(100001).copy(role = "user", sequence = null)
            state.value = state.value.copy(messages = listOf(trigger), pendingTriggerId = trigger.id)
            val history = ConversationContinuity(this, state, repository, { true }, {}, { error(it) })
            coEvery { repository.page("chat", PageRequest()) } returnsMany
                listOf(
                    MessagePage(listOf(row(99999)), newer = "new", atLatest = false),
                    MessagePage(listOf(row(100000), trigger.copy(sequence = 100001))),
                )
            history.refresh("chat")
            advanceUntilIdle()
            assertEquals(
                trigger.id,
                state.value.messages
                    .last()
                    .id,
            )
            assertEquals(trigger.id, state.value.pendingTriggerId)
            history.navigate(TranscriptDirection.Latest)
            advanceUntilIdle()
            assertNull(state.value.pendingTriggerId)
            assertEquals(
                100001L,
                state.value.messages
                    .single { it.id == trigger.id }
                    .sequence,
            )
        }

    @Test fun acceptedSendLeavesDetachedHistoryBeforeShowingTheNewTurn() =
        runTest {
            val repository = mockk<HistoryRepository>()
            val anchor = row(300)
            val earlier = MessagePage(listOf(anchor), newer = "next", atLatest = false)
            val saved = SavedStateHandle(mapOf(READING_ANCHOR to anchor.id))
            state.value =
                state.value.copy(
                    window = TranscriptWindow(listOf(earlier)),
                    messages = earlier.messages,
                    sourceMessageId = anchor.id,
                    draft = "Typed while uploading",
                )
            val latest = MessagePage(listOf(row(100000), row(100001).copy(role = "user")))
            coEvery { repository.page("chat", PageRequest()) } returns latest
            val history = ConversationContinuity(this, state, repository, { true }, {}, { error(it) })
            val started = ChatRunStart(conversation, emptyList(), "run", "m100001")
            val admitted = history.admitted(started, "Original message", saved)
            assertEquals("m100001", admitted.messages.single().id)
            assertEquals("Typed while uploading", admitted.draft)
            assertNull(admitted.sourceMessageId)
            assertNull(saved.get<String>(READING_ANCHOR))
            advanceUntilIdle()
            assertEquals(latest.messages, state.value.messages)
            assertTrue(state.value.window.atLatest)
            assertNull(state.value.pendingTriggerId)
            coVerify(exactly = 1) { repository.page("chat", PageRequest()) }
        }

    @Test fun pendingTurnStaysAtTheLiveTailWhenTheReaderPagesBackDuringStreaming() {
        val earlier = MessagePage(listOf(row(25)), newer = "next", atLatest = false)
        val trigger = row(100001).copy(role = "user", sequence = null)
        val active =
            state.value.copy(
                messages = earlier.messages + trigger,
                window = TranscriptWindow(listOf(earlier)),
                pendingTriggerId = trigger.id,
                activeRunId = "run",
                streamedContent = listOf(RunContent("text", text = "In progress")),
            )
        assertEquals(listOf("m25"), active.timeline().map { it.message.id })
        val latest = MessagePage(listOf(row(100000)))
        val tail = active.copy(messages = latest.messages + trigger, window = TranscriptWindow(listOf(latest)))
        assertEquals(listOf("m100000", trigger.id, "run:run"), tail.timeline().map { it.message.id })
    }

    @Test fun streamCarriesSourcesThroughSparseCompletionAndClearsOnNewIdentity() {
        val source = """{"conversationId":"android","messageId":"m","title":"Release"}"""
        val answer = """{"message":{"id":"a","content":[{"type":"text","text":"Done"}],"conversationSources":[$source]}}"""
        val message = RunEvent("message.completed", 1, Json.parseToJsonElement(answer))
        val start = state.value.copy(presentationRunId = "run", conversations = listOf(conversation, conversation.copy(id = "android")))
        val first = ChatRunEventReducer.reduce(start, message)
        val complete = ChatRunEventReducer.reduce(first, RunEvent("run.completed", 2, null))
        assertEquals(
            "android",
            complete
                .timeline()
                .single()
                .message.conversationSources
                .single()
                .conversationId,
        )
        val replacement = RunEvent("message.completed", 3, Json.parseToJsonElement("""{"message":{"id":"b"}}"""))
        assertTrue(ChatRunEventReducer.reduce(complete, replacement).streamedSources.isEmpty())
    }

    @Test fun unavailableSourcesCloseThePreviewAndStayHiddenOnRetainedPagesAndStreamResults() {
        val withdrawn = ConversationSource("other", "source", "Release")
        val valid = ConversationSource("valid", "original", "Public roadmap")
        val other = conversation.copy(id = withdrawn.conversationId)
        val available = listOf(conversation, conversation.copy(id = valid.conversationId))
        val sources = listOf(withdrawn, valid)
        val start =
            state.value.copy(
                conversations = available + other,
                messages = listOf(row(1).copy(conversationSources = sources)),
                preview = SourcePreview(withdrawn),
                resultMessageId = "new",
                streamedSources = sources,
            )
        assertEquals(listOf(sources, sources), start.timeline().map { it.message.conversationSources })
        for (summaries in listOf(available, available + other.copy(fresh = true))) {
            val refreshed = conversationListLoaded(start, summaries)
            assertNull(refreshed.preview)
            assertEquals(listOf(listOf(valid), listOf(valid)), refreshed.timeline().map { it.message.conversationSources })
        }
        val fresh = conversationListLoaded(start, listOf(conversation.copy(fresh = true), other))
        assertNull(fresh.preview)
        assertTrue(fresh.timeline().all { it.message.conversationSources.isEmpty() })
    }

    @Test fun previewUsesOnlyTheSelectedAnswerAndDiscardsCancelledResponses() =
        runTest {
            val repository = mockk<HistoryRepository>()
            val ref = ConversationSource("other", "source", "Release")
            val response = CompletableDeferred<MessagePage>()
            state.value =
                state.value.copy(
                    conversations = listOf(conversation, conversation.copy(id = ref.conversationId)),
                    messages = listOf(row(100000).copy(conversationSources = listOf(ref))),
                    draft = "Still here",
                )
            val history = ConversationContinuity(this, state, repository, { true }, {}, { error(it) })
            val request = PageRequest(around = "source", origin = "chat", answer = "m100000", limit = 1)
            coEvery { repository.page("other", request) } coAnswers { response.await() }
            history.preview(ref, "wrong")
            assertNull(state.value.preview)
            history.preview(ref, "m100000")
            advanceUntilIdle()
            assertTrue(state.value.preview?.loading == true)
            history.preview(null, null)
            response.complete(MessagePage(listOf(row(4).copy(conversationId = "other", id = "source"))))
            advanceUntilIdle()
            assertNull(state.value.preview)
            assertEquals("Still here", state.value.draft)
            coVerify(exactly = 1) { repository.page("other", request) }
            coVerify(exactly = 0) { repository.markRead(any(), any()) }
        }

    @Test fun sameTitleNumbersStayStableAcrossSearchAndPinOrderWithoutRenamingChats() {
        val early = conversation.copy(id = "a", createdAt = "2026-12-18T23:00:00Z")
        val late = conversation.copy(id = "b", createdAt = "2026-12-19T02:00:01+03:00", pinnedAt = "2026-12-22T13:00:00Z")
        val tie = late.copy(id = "c", title = " RELEase ", pinnedAt = null)
        val values = listOf(tie, late, early, early)
        val numbers = mapOf("a" to 1, "b" to 2, "c" to 3)
        assertEquals(numbers, conversationTitleNumbers(values))
        assertEquals(numbers, conversationTitleNumbers(values.reversed()))
        assertEquals(listOf(late), conversationGroups(values, "Release (2)").first)
        assertEquals("Release", late.title)
        assertTrue(conversationTitleNumbers(listOf(early)).isEmpty())
    }

    @Test fun pinsCompareUtcInstantsDeduplicateAndReturnToTheCorrectActivitySlot() {
        val older = conversation.copy(id = "old", pinnedAt = "2026-12-21T13:00:00+02:00", pinRevision = 2)
        val newest = conversation.copy(id = "new", pinnedAt = "2026-12-21T12:30:00Z", pinRevision = 4)
        val other = conversation.copy(id = "project", projectId = "active")
        val activity = listOf(other, newest, conversation, older, older)
        val (pins, recent) = conversationGroups(activity, " release ")
        assertEquals(listOf(newest, older), pins)
        assertEquals(listOf(other, conversation), recent)
        assertEquals(1, ChatsAction.Pin("new", 3, true).newPosition(pins, recent, true))
        assertNull(ChatsAction.Pin("new", 4, true).newPosition(pins, recent, true))
        val removed = newest.copy(pinnedAt = null, pinRevision = 5)
        val after = listOf(other, removed, conversation)
        val request = ChatsAction.Pin("new", 4, false)
        assertEquals(4, request.newPosition(listOf(older), after, true))
        assertEquals(3, request.newPosition(listOf(older), after, false))
        assertEquals(1, request.newPosition(emptyList(), after, false))
        assertEquals(listOf(other, newest, conversation, older, older), activity)
    }

    private interface HistoryRepository :
        ConversationRepository,
        ConversationHistory
}
