package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.model.insights.Insight
import com.gaiaframework.gaia.core.model.insights.InsightFeed
import com.gaiaframework.gaia.core.model.insights.InsightFeedback
import com.gaiaframework.gaia.core.model.insights.InsightQuietOptions
import com.gaiaframework.gaia.core.model.insights.InsightScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.time.Instant

/** Opt-in test against the framework's disposable Insights.local.mts owner. */
class InsightApiAcceptanceTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test fun updatesInlineDateQuestionsWithoutChangingDelivery() =
        runBlocking {
            val path = System.getenv("GAIA_ANDROID_INSIGHTS_FIXTURE").orEmpty()
            assumeTrue(path.isNotBlank())
            val fixture = json.parseToJsonElement(File(path).readText()).jsonObject
            val endpoint = fixture.getValue("GAIA_INSIGHTS_FIXTURE_API").jsonPrimitive.content
            require(endpoint.matches(Regex("http://127[.]0[.]0[.]1:[0-9]+/api/v1")))
            require(URI(endpoint).port in 1024..65535 && URI(endpoint).port !in setOf(3000, 3001))
            val client = InsightOwnerSession(endpoint, fixture.getValue("GAIA_INSIGHTS_FIXTURE_TOKEN").jsonPrimitive.content).repository
            val original = client.preferences()
            val previous = requireNotNull(original.clarifyDates)
            assertTrue("learned" in original.sources && "commitment" in original.categories)
            try {
                client.update(original, original.copy(clarifyDates = !previous))
                val changed = client.preferences()
                assertTrue(changed == original.copy(revision = changed.revision, clarifyDates = !previous))
            } finally {
                val current = client.preferences()
                if (current.clarifyDates != previous) client.update(current, current.copy(clarifyDates = previous))
            }
            val restored = client.preferences()
            assertTrue(restored == original.copy(revision = restored.revision))
        }

    @Test fun reviewsEvidenceDraftAndCrossClientSnooze() =
        runBlocking {
            val path = System.getenv("GAIA_ANDROID_INSIGHTS_FIXTURE").orEmpty()
            assumeTrue(path.isNotBlank())
            val fixture = json.parseToJsonElement(File(path).readText()).jsonObject
            val endpoint = fixture.getValue("GAIA_INSIGHTS_FIXTURE_API").jsonPrimitive.content
            require(endpoint.matches(Regex("http://127[.]0[.]0[.]1:[0-9]+/api/v1")))
            require(URI(endpoint).port in 1024..65535 && URI(endpoint).port !in setOf(3000, 3001))
            val bearer = fixture.getValue("GAIA_INSIGHTS_FIXTURE_TOKEN").jsonPrimitive.content
            val second = signIn(endpoint, fixture)
            check(second != bearer) { "The observer needs a separate owner session." }
            val client = InsightOwnerSession(endpoint, bearer).repository
            val observer = InsightOwnerSession(endpoint, second)
            val scope = InsightScope()
            val status = client.status()
            assertTrue(status.available && status.canNotify && status.canSpeak)
            val settings = client.settings(status)
            assertTrue(settings.preferences.enabled)
            val entry = client.list(scope, InsightFeed.Inbox, null).items.single()
            val item = client.detail(entry.id)
            val statement = "I will rehearse the observatory briefing tomorrow."
            assertEquals(statement, item.summary)
            assertTrue(item.evidence.any { it.excerpt == statement })
            assertTrue("allow_checklist_refresh" in item.actions)
            assertTrue(status.reviewEnabled)
            verifyReviews(client, observer)
            val preview = client.preview(item, "draft")
            val receipt = client.execute(item, preview.id)
            assertTrue(receipt.summary.contains(statement))
            client.diagnostics()
            client.previewHistory(scope, settings.preferences.revision)
            val until = Instant.now().plusSeconds(3600).toString()
            val snoozed = client.feedback(item, InsightFeedback.Snooze, until)
            try {
                val other = observer.repository
                assertTrue(other.list(scope, InsightFeed.Inbox, null).items.isEmpty())
                assertEquals("snoozed", other.detail(item.id).state)
                val history = other.list(scope, InsightFeed.History, null)
                assertEquals(item.id, history.items.single().id)
            } finally {
                client.feedback(snoozed, InsightFeedback.Undo)
            }
            assertEquals("active", client.detail(item.id).state)
            verifyDiscussion(observer, client.detail(item.id))
        }

    private suspend fun verifyDiscussion(
        owner: InsightOwnerSession,
        item: Insight,
    ) {
        val repository = owner.repository
        val ceiling = requireNotNull(repository.status().modelRequestCeiling)
        assertTrue(ceiling in 0..1000)
        val previous = repository.preferences()
        val zero = repository.update(previous, previous.copy(dailyModelLimit = 0))
        assertEquals(0, repository.preferences().dailyModelLimit)
        val scope = InsightScope()
        val current = repository.detail(item.id)
        val prompt = owner.discussion.preview(current, scope)
        assertTrue(prompt.endsWith("\"${item.summary}\""))
        if (System.getenv("GAIA_ANDROID_INSIGHTS_DISCUSSION_SEND") == "1") {
            val receipt = owner.discussion.send(current, scope, "Synthetic Android check. Reply only OK. Use no tools.")
            assertTrue(receipt.conversationId.isNotBlank() && receipt.runId.isNotBlank())
        }
        val previousLimit = previous.dailyModelLimit ?: ceiling
        if (previousLimit > 0) {
            repository.update(zero, zero.copy(dailyModelLimit = previousLimit))
            assertEquals(previousLimit, repository.preferences().dailyModelLimit)
        }
    }

    private suspend fun verifyReviews(
        client: NetworkInsightRepository,
        observer: InsightOwnerSession,
    ) {
        val other = observer.repository
        val scope = InsightScope()
        val before = client.preferences()
        val report = client.quiet(scope, InsightQuietOptions(dailyLimit = 0))
        requireNotNull(report.preview)
        assertEquals(before, other.preferences())
        val snapshot = client.catchUp(scope)
        val item = snapshot.items.single()
        assertEquals(
            item.id,
            other
                .catchUp(scope)
                .items
                .single()
                .id,
        )
        observer.awaitLiveReview {
            assertEquals(1, client.acknowledge(scope, requireNotNull(snapshot.checkpoint)))
        }
        assertTrue(other.catchUp(scope).items.isEmpty())
        val after = other.list(scope, InsightFeed.Inbox, null).items.single()
        assertEquals(item.id, after.id)
        assertEquals(item.read, after.read)
        assertEquals(item.revision, after.revision)
    }

    private fun signIn(
        endpoint: String,
        fixture: JsonObject,
    ): String {
        val body = JsonObject(fixture.filterKeys { it == "email" || it == "password" })
        val request =
            Request
                .Builder()
                .url("$endpoint/auth/login")
                .header("X-GAIA-Client", "gaia-web")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .build()
        val http =
            OkHttpClient
                .Builder()
                .followRedirects(false)
                .retryOnConnectionFailure(false)
                .build()
        return http.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "Observer login returned HTTP ${response.code}." }
            val cookie = Cookie.parseAll(request.url, response.headers).single { it.name == "gaia_access" }
            URLDecoder.decode(cookie.value, "UTF-8")
        }
    }
}
