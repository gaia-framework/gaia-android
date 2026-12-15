package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.domain.features.InsightFailure
import com.gaiaframework.gaia.core.domain.features.InsightIssue
import com.gaiaframework.gaia.core.model.insights.ContinuityChange
import com.gaiaframework.gaia.core.model.insights.GoalStep
import com.gaiaframework.gaia.core.model.insights.InsightScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URI
import java.util.UUID

/** Disposable loopback owner only. Never use real tracking lines or send fixture credentials to devices. */
class InsightContinuityAcceptanceTest {
    private val scope = InsightScope()

    @Test fun changesAndRestoresSettingsAndGoals() =
        runBlocking {
            val path = System.getenv("GAIA_ANDROID_INSIGHTS_CONTINUITY_FIXTURE").orEmpty()
            assumeTrue(path.isNotBlank())
            val fixture = Json.parseToJsonElement(File(path).readText()).jsonObject
            val endpoint = fixture.getValue("GAIA_INSIGHTS_FIXTURE_API").jsonPrimitive.content
            require(endpoint.matches(Regex("http://127[.]0[.]0[.]1:[0-9]+/api/v1")))
            require(URI(endpoint).port in 1024..65535 && URI(endpoint).port !in setOf(3000, 3001))
            val client = InsightOwnerSession(endpoint, fixture.getValue("GAIA_INSIGHTS_FIXTURE_TOKEN").jsonPrimitive.content).repository
            assertTrue(client.status().continuityEnabled)
            val original = client.continuity(scope)
            val title = "Android check " + UUID.randomUUID().toString().take(8)
            try {
                val choice = ContinuityChange.Settings(smartCatchUp = !original.smartCatchUp)
                val updated = client.changeContinuity(scope, original.revision, choice)
                assertEquals(!original.smartCatchUp, updated.smartCatchUp)
                assertEquals(original.rememberFeedback, updated.rememberFeedback)
                val stale = runCatching { client.changeContinuity(scope, original.revision, choice) }.exceptionOrNull()
                assertEquals(InsightIssue.Conflict, (stale as? InsightFailure)?.issue)
                checkGoal(client, title)
            } finally {
                val current = client.continuity(scope)
                current.goals.singleOrNull { it.title == title }?.let { owned ->
                    client.changeContinuity(scope, current.revision, ContinuityChange.DeleteGoal(owned.id))
                }
                val latest = client.continuity(scope)
                if (latest.smartCatchUp != original.smartCatchUp) {
                    client.changeContinuity(scope, latest.revision, ContinuityChange.Settings(smartCatchUp = original.smartCatchUp))
                }
            }
            val restored = client.continuity(scope)
            assertEquals(original.goals, restored.goals)
            assertEquals(original.smartCatchUp, restored.smartCatchUp)
        }

    private suspend fun checkGoal(
        client: NetworkInsightRepository,
        title: String,
    ) {
        val create = ContinuityChange.SaveGoal(null, title, "active", listOf(GoalStep("Check sample")))
        val created = client.changeContinuity(scope, client.continuity(scope).revision, create)
        val id = created.goals.single { it.title == title }.id
        val edit = create.copy(id = id, state = "paused", steps = listOf(GoalStep("Check sample", true)))
        val paused = client.changeContinuity(scope, created.revision, edit)
        val saved = paused.goals.single { it.id == id }
        assertEquals("paused", saved.state)
        assertTrue(saved.steps.single().done)
        val complete = client.changeContinuity(scope, paused.revision, edit.copy(state = "completed"))
        assertEquals("completed", complete.goals.single { it.id == id }.state)
    }
}
