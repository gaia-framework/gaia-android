package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightFeed
import com.gaiaframework.gaia.core.model.insights.InsightFeedback
import com.gaiaframework.gaia.core.model.insights.InsightPreferences
import com.gaiaframework.gaia.core.model.insights.InsightResponse
import com.gaiaframework.gaia.core.model.insights.InsightScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URI
import java.time.Instant

/** Only a disposable loopback account. A test commitment is intentionally left acknowledged. */
class InsightReliabilityAcceptanceTest {
    private fun owner(variable: String): NetworkInsightRepository {
        val path = System.getenv(variable).orEmpty()
        assumeTrue(path.isNotBlank())
        val fixture = Json.parseToJsonElement(File(path).readText()).jsonObject
        val endpoint = fixture.getValue("GAIA_INSIGHTS_FIXTURE_API").jsonPrimitive.content
        require(endpoint.matches(Regex("http://127[.]0[.]0[.]1:[0-9]+/api/v1")))
        require(URI(endpoint).port in 1024..65535 && URI(endpoint).port !in setOf(3000, 3001))
        return InsightOwnerSession(endpoint, fixture.getValue("GAIA_INSIGHTS_FIXTURE_TOKEN").jsonPrimitive.content).repository
    }

    @Test fun exercisesRealPriorityAndDeliveryContract() =
        runBlocking {
            val client = owner("GAIA_ANDROID_INSIGHTS_RELIABILITY_FIXTURE")
            assertTrue(client.status().reliabilityEnabled)
            val original = client.preferences()
            val item = client.list(InsightScope(), InsightFeed.Inbox, null).items.first { it.delivery?.canProtect == true }
            try {
                applyPolicy(client, original)
                reviewDeadline(client, client.detail(item.id))
            } finally {
                val current = client.preferences()
                client.update(current, original.copy(revision = current.revision))
            }
            assertEquals(original.reliability, client.preferences().reliability)
        }

    @Test fun acceptsReversesAndDismissesRealRankingProposal() =
        runBlocking {
            val client = owner("GAIA_ANDROID_INSIGHTS_RANKING_FIXTURE")
            val original = client.preferences()
            val scope = InsightScope()
            val rows = client.list(scope, InsightFeed.Inbox, null).items.filter { it.kind == "commitment" }
            require(rows.size == 2)
            try {
                applyPolicy(client, original)
                rows.forEach { client.respond(it, InsightResponse.Useful) }
                val review = client.continuity(scope)
                val suggestion = review.suggestions.single()
                assertFalse(suggestion.undo)
                val accept = ContinuityChange.Suggestion(suggestion.id, accept = true)
                val accepted = client.changeContinuity(scope, review.revision, accept)
                val undo = accepted.suggestions.single()
                assertTrue(undo.undo)
                val restored = client.changeContinuity(scope, accepted.revision, accept.copy(id = undo.id))
                assertFalse(restored.suggestions.single().undo)
                val dismiss = ContinuityChange.Suggestion(restored.suggestions.single().id, accept = false)
                assertTrue(client.changeContinuity(scope, restored.revision, dismiss).suggestions.isEmpty())
            } finally {
                val current = client.preferences()
                client.update(current, original.copy(revision = current.revision))
            }
        }

    @Test fun reviewsAndResetsActivityWithNoChannelGrant() =
        runBlocking {
            val client = owner("GAIA_ANDROID_INSIGHTS_LEARNING_FIXTURE")
            val original = client.preferences()
            val scope = InsightScope()
            val inbox = client.list(scope, InsightFeed.Inbox, null)
            val rows = inbox.items.filter { it.kind == "commitment" }.take(3)
            require(rows.size == 3 && original.briefingTime == null)
            val policy = requireNotNull(original.reliability).copy(learnBehavior = true, planning = true, predictiveAlerts = true)
            val snoozed = mutableListOf<Insight>()
            try {
                val active = client.update(original, original.copy(personalize = true, reliability = policy))
                assertEquals(policy, client.preferences().reliability)
                val until = Instant.now().plusSeconds(3600).toString()
                for (item in rows) snoozed.add(client.feedback(item, InsightFeedback.Snooze, until))
                val review = client.continuity(scope)
                assertEquals(3, review.signals.count { it.reason == "behavior_snoozed" })
                assertEquals("channels", review.suggestions.single().effect)
                assertEquals(active.push, client.preferences().push)
                client.update(active, active.copy(briefingTime = "14:30"))
                useBriefing(client, scope)
            } finally {
                for (item in snoozed) client.feedback(item, InsightFeedback.Undo)
                val current = client.preferences()
                client.update(current, original.copy(revision = current.revision))
            }
            assertEquals(original.reliability, client.preferences().reliability)
        }

    private suspend fun useBriefing(
        client: NetworkInsightRepository,
        scope: InsightScope,
    ) {
        val review = client.continuity(scope)
        val offer = review.suggestions.single()
        assertEquals("briefing", offer.effect)
        val applied = client.changeContinuity(scope, review.revision, ContinuityChange.Suggestion(offer.id, true))
        val undo = applied.suggestions.single()
        assertEquals("briefing", undo.effect)
        assertTrue(undo.undo)
        val restored = client.changeContinuity(scope, applied.revision, ContinuityChange.Suggestion(undo.id, true))
        assertFalse(restored.suggestions.single().undo)
        val reset = client.changeContinuity(scope, restored.revision, ContinuityChange.Reset())
        assertTrue(reset.signals.isEmpty() && reset.suggestions.isEmpty())
    }

    private suspend fun applyPolicy(
        client: NetworkInsightRepository,
        original: InsightPreferences,
    ) {
        val policy =
            requireNotNull(original.reliability).copy(
                priorities = listOf("Release blockers", "Deadlines"),
                reserve = 1,
                bypassCooldown = true,
                retryMinutes = 15,
                retryLimit = 2,
                planning = true,
                effortMinutes = 45,
                travelMinutes = 10,
                learnOutcomes = true,
            )
        val next = original.copy(personalize = true, reliability = policy)
        assertEquals(policy, client.update(original, next).reliability)
        assertEquals(policy, client.preferences().reliability)
        val error = runCatching { client.update(original, next) }.exceptionOrNull()
        assertEquals(InsightIssue.Conflict, (error as? InsightFailure)?.issue)
    }

    private suspend fun reviewDeadline(
        client: NetworkInsightRepository,
        item: Insight,
    ) {
        var current = client.respond(item, InsightResponse.Protect)
        assertTrue(requireNotNull(current.delivery).protected)
        assertEquals("critical", current.priority)
        for (action in InsightResponse.entries.filter { it.feedback }) {
            current = client.respond(current, action)
            val expected = action.key.takeUnless { action == InsightResponse.ClearOutcome }
            assertEquals(expected, requireNotNull(current.delivery).outcome)
        }
        current = client.respond(current, InsightResponse.Unprotect)
        assertFalse(requireNotNull(current.delivery).protected)
        val result = client.respond(current, InsightResponse.Acknowledge)
        assertTrue(requireNotNull(result.delivery).acknowledged)
        val timeline = requireNotNull(client.detail(item.id).delivery)
        assertTrue(timeline.acknowledged)
        assertTrue(timeline.events.any { it.stage == "acknowledged" })
    }
}
