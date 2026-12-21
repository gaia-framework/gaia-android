package com.gaiaframework.gaia.feature.chats.answers

import com.gaiaframework.gaia.core.domain.chat.AnswerRepository
import com.gaiaframework.gaia.core.model.AnswerKey
import com.gaiaframework.gaia.core.model.AnswerSelections
import com.gaiaframework.gaia.core.model.PendingReviews
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnswerStoreTest {
    private val items = listOf(AnswerItem("One", "a", ""), AnswerItem("Two", "b", ""))
    private val nodes =
        listOf(
            Block("check", "checkbox", "Flag", "false"),
            Block("rate", "slider", "Rate", "4|2|10|2"),
            Block("choice", "select", "Pick", items = items),
            Block("todo", "checklist", "Tasks", items = items),
            Block("comment", "input", ""),
            Block("date", "date", ""),
        )
    private val key = AnswerKey("chat", "answer", "call")
    private val part = Part("call", Document("Plan", nodes, false, 300, false), key)

    private class Server(
        private val history: Map<AnswerKey, AnswerSelections> = emptyMap(),
    ) : AnswerRepository {
        var latest = AnswerSelections(0, emptyMap())
        var writes = 0

        override suspend fun load(key: AnswerKey): AnswerSelections = history[key] ?: latest

        override suspend fun save(
            key: AnswerKey,
            selections: AnswerSelections,
        ): AnswerSelections? {
            delay(500)
            writes++
            if (latest.revision != selections.revision) return null
            latest = selections.copy(revision = selections.revision + 1)
            return latest
        }

        override suspend fun approvals(cursor: String?) = PendingReviews(emptyList(), null, false)
    }

    @Test fun discreteSliderUsesNativeStopsAndBoundsLargeScales() {
        assertEquals(19, sliderSpec("70|20|120|5").materialSteps)
        assertEquals(2, sliderSpec("0.2|0|0.3|0.1").materialSteps)

        val dense = sliderSpec("500000|0|1000000|1")
        assertEquals(0, dense.materialSteps)
        assertEquals("500001", dense.adjacent(dense.initial, increase = true))
        assertEquals("499999", dense.adjacent(dense.initial, increase = false))

        val uneven = sliderSpec("0.5|0|1|0.3")
        assertEquals(0, uneven.materialSteps)
        assertEquals("0.6", uneven.adjacent(uneven.initial, increase = true))
        assertEquals("0.3", uneven.adjacent(uneven.initial, increase = false))
        assertEquals("0.9", uneven.fromFraction(1f))
        assertNull(uneven.adjacent(0.9, increase = true))
        assertNull(uneven.adjacent(0.0, increase = false))
    }

    @Test fun persistOnlyValidatedSelectionsAndMatchRevisionsByLabel() {
        val inputs =
            mapOf("check" to "true", "rate" to "6", "choice" to "b", "todo" to "10", "comment" to "private", "date" to "2027-01-01")
        val values = nodes.encode(inputs)
        assertEquals(mapOf("check" to "true", "choice" to "1", "rate" to "6", "todo" to "10"), values)
        val changed = nodes.map { it.copy(items = it.items.reversed()) }
        val inherited = changed.inherit(nodes, nodes.restore(values))
        assertEquals(mapOf("check" to "true", "choice" to "b", "rate" to "6", "todo" to "01"), inherited)
        assertTrue(nodes.restore(mapOf("check" to "1", "rate" to "7", "choice" to "10", "todo" to "100")).isEmpty())
    }

    @Test fun modelRevisionKeepsFoodBudgetWhenOnlyTheSliderCaptionChanges() =
        runTest {
            val slider = Block("foodPerDay", "slider", "Daily Food · USD per day", "60|20|120|5")
            val original = part.copy(document = part.document.copy(nodes = listOf(slider)))
            val revised =
                Part(
                    "update",
                    original.document.copy(nodes = listOf(slider.copy(label = "Daily food · USD")), revises = true),
                    AnswerKey("chat", "revision", "update"),
                )
            val saved = AnswerSelections(1, mapOf("foodPerDay" to "70"))
            val server = Server(mapOf(key to saved))
            val store = AnswerStore(this, server)

            store.connect(revised, listOf(original))
            advanceUntilIdle()

            assertEquals(ChoiceState(saved.values, SaveStatus.Saved), store.state.value)
            assertEquals(saved, server.latest)
            assertEquals(1, server.writes)
        }

    @Test fun rewordedSliderCannotCarryAcrossChangedIdentityOrScale() {
        val original = Block("foodPerDay", "slider", "Daily food", "60|20|120|5")
        val renamed = original.copy(label = "Daily meals")
        val saved = mapOf(original.id to "70")

        fun inherited(block: Block) = listOf(block).inherit(listOf(original), saved)

        assertTrue(inherited(renamed.copy(id = "transport")).isEmpty())
        assertTrue(inherited(renamed.copy(value = "65|20|120|5")).isEmpty())
        assertTrue(inherited(renamed.copy(value = "60|10|120|5")).isEmpty())
        assertTrue(inherited(renamed.copy(value = "60|20|150|5")).isEmpty())
        assertTrue(inherited(renamed.copy(value = "60|20|120|10")).isEmpty())
        assertEquals(saved, inherited(original.copy(value = "60|20|150|5")))
        assertTrue(inherited(original.copy(value = "60|20|65|5")).isEmpty())

        val changedFlag = nodes.first().copy(label = "Different flag")
        assertTrue(listOf(changedFlag).inherit(nodes, mapOf("check" to "true")).isEmpty())
    }

    @Test fun hydrationAndSerializedSavesPreserveNewerEdits() =
        runTest {
            val server = Server()
            val store = AnswerStore(this, server)
            store.connect(part.copy(key = null), emptyList())
            store.change("check", "true")
            store.connect(part, emptyList())
            advanceTimeBy(300)
            store.change("rate", "6")
            store.change("comment", "never sent")
            advanceUntilIdle()
            assertEquals(2, server.writes)
            assertEquals(mapOf("check" to "true", "rate" to "6"), server.latest.values)
            store.reset()
            advanceUntilIdle()
            assertTrue(server.latest.values.isEmpty())
            assertEquals("never sent", store.state.value.inputs["comment"])
        }

    @Test fun conflictNeverRetriesOverAnotherClientsChanges() =
        runTest {
            val server = Server()
            val store = AnswerStore(this, server)
            store.connect(part, emptyList())
            advanceUntilIdle()
            server.latest = AnswerSelections(3, mapOf("rate" to "8"))
            store.change("rate", "4")
            advanceUntilIdle()
            assertEquals(SaveStatus.Conflict, store.state.value.status)
            store.change("rate", "2")
            advanceUntilIdle()
            store.retry()
            advanceUntilIdle()
            assertEquals("8", store.state.value.inputs["rate"])
            assertEquals(1, server.writes)
        }

    @Test fun openingSavedChoicesDoesNotRewriteUnknownSelections() =
        runTest {
            val server = Server()
            server.latest = AnswerSelections(2, mapOf("check" to "true", "unknown" to "1"))
            val store = AnswerStore(this, server)
            store.connect(part, emptyList())
            advanceUntilIdle()
            assertEquals(0, server.writes)
            assertEquals(ChoiceState(mapOf("check" to "true"), SaveStatus.Saved), store.state.value)
        }
}
