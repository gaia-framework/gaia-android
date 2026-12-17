package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.model.insights.Assumption
import com.gaiaframework.gaia.core.model.insights.FitStatus
import com.gaiaframework.gaia.core.model.insights.InsightScope
import com.gaiaframework.gaia.core.model.insights.PlanningQuery
import com.gaiaframework.gaia.core.model.insights.PlanningReview
import com.gaiaframework.gaia.core.network.InsightApi
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.time.Instant

class PlanningContractTest {
    private val json =
        Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    private val at = Instant.parse("2027-01-04T15:00:00Z")
    private val scope = InsightScope("p", "a")
    private val next = """{"revision":3,"asOf":"$at","availableMinutes":20,"status":"no_fit","limitations":[]}"""
    private val review = """{"revision":3,"asOf":"$at","assumption":"Later","affected":[],"limitations":["Unknown"]}"""

    private fun client(server: MockWebServer) =
        NetworkInsightRepository(
            Retrofit
                .Builder()
                .baseUrl(server.url("/api/v1/"))
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(InsightApi::class.java),
        )

    @Test fun everyScenarioIsDestinationAndRevisionBoundAndOnlySendsOneAssumption() =
        runBlocking {
            val changes =
                mapOf(
                    Assumption.Target(at) to setOf("type", "targetAt"),
                    Assumption.Delay(at) to setOf("type", "startAt"),
                    Assumption.Busy(at, at.plusSeconds(3600)) to setOf("type", "startAt", "endAt"),
                    Assumption.Dependency(at) to setOf("type", "availableAt"),
                    Assumption.Effort(2, 75) to setOf("type", "minutes", "step"),
                    Assumption.Prioritize("other") to setOf("type", "beforeGoalId"),
                )
            MockWebServer().use { server ->
                val client = client(server)
                for ((change, keys) in changes) {
                    server.enqueue(MockResponse().setBody(review))
                    val result = client.evaluate(scope, 3, PlanningQuery.Compare("goal", change)) as PlanningReview.Comparison
                    assertEquals(listOf("Unknown"), result.limitations)
                    val request = server.takeRequest()
                    assertEquals("/api/v1/me/insights/planning/scenario", request.path)
                    assertEquals("POST", request.method)
                    val body = json.parseToJsonElement(request.body.readUtf8()).jsonObject
                    assertEquals(setOf("goalId", "projectId", "assistantId", "revision", "scenario"), body.keys)
                    assertEquals("3", body.getValue("revision").jsonPrimitive.content)
                    assertEquals("p", body.getValue("projectId").jsonPrimitive.content)
                    assertEquals("a", body.getValue("assistantId").jsonPrimitive.content)
                    assertEquals(keys, body.getValue("scenario").jsonObject.keys)
                }
                assertEquals(6, server.requestCount)
            }
        }

    @Test fun nextActionRejectsStaleAndImpossibleResponses() =
        runBlocking {
            assertThrows(IllegalArgumentException::class.java) { PlanningQuery.Available(0) }
            assertThrows(IllegalArgumentException::class.java) { PlanningQuery.Available(10, at) }
            MockWebServer().use { server ->
                val client = client(server)
                val query = PlanningQuery.Available(until = at)
                server.enqueue(MockResponse().setBody(next))
                val result = client.evaluate(InsightScope(), 3, query) as PlanningReview.Next
                assertEquals(FitStatus.NoFit, result.status)
                assertNull(result.recommendation)
                val request = server.takeRequest()
                assertEquals("/api/v1/me/insights/planning/next", request.path)
                val payload = json.parseToJsonElement(request.body.readUtf8()).jsonObject
                assertEquals(setOf("revision", "availableUntil"), payload.keys)
                assertEquals(at.toString(), payload.getValue("availableUntil").jsonPrimitive.content)
                server.enqueue(MockResponse().setBody(next))
                val stale = runCatching { client.evaluate(scope, 2, query) }.exceptionOrNull()
                assertEquals(InsightIssue.Conflict, (stale as? InsightFailure)?.issue)
                server.enqueue(MockResponse().setBody(next.replace("no_fit", "recommended")))
                val invalid = runCatching { client.evaluate(scope, 3, query) }.exceptionOrNull()
                assertEquals(InsightIssue.Unsupported, (invalid as? InsightFailure)?.issue)
            }
        }
}
