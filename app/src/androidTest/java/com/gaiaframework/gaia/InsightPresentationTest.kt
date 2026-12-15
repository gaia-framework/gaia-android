package com.gaiaframework.gaia

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.insights.NetworkInsightDiscussion
import com.gaiaframework.gaia.core.data.features.insights.NetworkInsightRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationCoordinator
import com.gaiaframework.gaia.core.domain.notifications.PushRegistrationState
import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.model.insights.InsightFeedback
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.InsightApi
import com.gaiaframework.gaia.core.notifications.NotificationDeepLink
import com.gaiaframework.gaia.feature.insights.InsightDestination
import com.gaiaframework.gaia.feature.insights.InsightsAction
import com.gaiaframework.gaia.feature.insights.InsightsScreen
import com.gaiaframework.gaia.feature.insights.InsightsViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean

class InsightPresentationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun scopedReviewEvidencePreviewSnoozeAndSettings() {
        MockWebServer().use { server ->
            val fixture = InsightFixture()
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val model = insightModel("http://127.0.0.1:${server.port}/api/v1/")
            var source: String? = null
            compose.setContent {
                GaiaTheme {
                    Surface(Modifier.fillMaxSize()) {
                        InsightsScreen(model, InsightDestination()) { chat, message -> source = "$chat/$message" }
                    }
                }
            }
            compose.waitUntil(15_000) { model.state.value.items.size == 1 && !model.state.value.busy }
            click("Review evidence")
            compose.waitUntil(10_000) { model.state.value.detail != null && !model.state.value.busy }
            click("Open source message")
            assertEquals("call-1/msg-1", source)
            click("Review investigation")
            compose.waitUntil(10_000) { model.state.value.preview != null && !model.state.value.busy }
            compose.onNodeWithText("Cancel").performClick()
            click("Preview watcher")
            compose.waitUntil(10_000) { model.state.value.preview != null && !model.state.value.busy }
            assertTrue(!fixture.executed.get())
            assertTrue(fixture.watcher.get())
            compose.onNodeWithText("Confirm").performClick()
            compose.waitUntil(10_000) { model.state.value.receipt != null && !model.state.value.busy }
            assertTrue(fixture.executed.get())
            compose.onNodeWithText("Open chat").performClick()
            assertEquals("chat/review-1/null", source)
            click("Review evidence")
            compose.waitUntil(10_000) { model.state.value.detail != null && !model.state.value.busy }
            click("More options")
            compose.onNodeWithText("Snooze for 1 hour").performClick()
            compose.waitUntil(10_000) {
                model.state.value.items
                    .isEmpty() &&
                    !model.state.value.busy
            }
            assertTrue(fixture.snoozed.get())
            compose.onNodeWithContentDescription("Insight settings").performClick()
            compose.waitUntil(10_000) { model.state.value.settingsOpen && !model.state.value.busy }
            click("Pause checks")
            compose.waitUntil(10_000) {
                model.state.value.settings
                    ?.preferences
                    ?.paused == true
            }
            assertTrue(fixture.paused.get())
        }
    }

    @Test fun pausedChannelsAllowWithdrawalButBlockNewOptIns() {
        MockWebServer().use { server ->
            val fixture = InsightFixture(pushEnabled = true)
            fixture.deliveryPaused.set(true)
            fixture.voice.set(true)
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val model = insightModel("http://127.0.0.1:${server.port}/api/v1/")
            compose.setContent {
                GaiaTheme {
                    Surface(Modifier.fillMaxSize()) {
                        InsightsScreen(model, InsightDestination(settings = true)) { _, _ -> }
                    }
                }
            }
            compose.waitUntil(15_000) { model.state.value.settings != null && !model.state.value.busy }
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Voice offers"))
            compose.onNodeWithText("In-app alerts").assertIsNotEnabled()
            compose.onNodeWithText("Push notifications").assertIsEnabled()
            compose
                .onNodeWithText("Voice offers")
                .assertIsEnabled()
                .performScrollTo()
                .performClick()
            compose.waitUntil(10_000) { !fixture.voice.get() && !model.state.value.busy }
            compose.onNodeWithText("Voice offers").assertIsNotEnabled()
            compose.onNodeWithText("Push notifications").performScrollTo().performClick()
            compose.waitUntil(10_000) { !fixture.push.get() && !model.state.value.busy }
            compose.onNodeWithText("Push notifications").assertIsNotEnabled()
        }
    }

    @Test fun repeatedIntentsRemainScopedAndRejectForeignLinks() {
        val link = NotificationDeepLink.resolve("/insights/i1", "notice")
        assertEquals(GaiaRoute.Insights(id = "i1", requestGeneration = 2), nativeDeepLinkRoute(deepLinkRoute(link), 2))
        assertEquals(GaiaRoute.Insights(id = "i1", requestGeneration = 3), nativeDeepLinkRoute(deepLinkRoute(link), 3))
        listOf("https://other.test/insights/i1", "/insights/%2E%2E", "/insights/i1/conversations/x").forEach {
            assertEquals("notifications", deepLinkRoute(NotificationDeepLink.resolve(it, "notice")))
        }
        assertEquals("insights/i1", deepLinkRoute(Uri.parse("https://self.test/insights/i1"), "https://self.test"))
        assertEquals("insights", deepLinkRoute(NotificationDeepLink.resolve("/insights", "notice")))
        listOf(
            "https://chat.gaiaframework.com/insights/i1",
            "https://self.test/insights/i1/extra",
            "https://other.test/insights",
            "gaia://insights/i1#fragment",
            "gaia://insights%2Fi1?notificationId=notice",
            "gaia://insights-project/p1?notificationId=notice",
            "gaia://insights-assistant/a1?notificationId=notice",
        ).forEach { assertEquals("notifications", deepLinkRoute(Uri.parse(it), "https://self.test")) }
    }

    @Test fun reviewsDiagnosticsAndAddsOnlyExplicitlySelectedCommitments() {
        MockWebServer().use { server ->
            val fixture = InsightFixture()
            server.dispatcher = fixture
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val model = insightModel("http://127.0.0.1:${server.port}/api/v1/")
            compose.setContent {
                GaiaTheme {
                    Surface(Modifier.fillMaxSize()) {
                        InsightsScreen(model, InsightDestination(settings = true)) { _, _ -> }
                    }
                }
            }
            compose.waitUntil(15_000) { model.state.value.settings != null && !model.state.value.busy }
            click("Check activity")
            compose.waitUntil(10_000) { model.state.value.diagnostics != null && !model.state.value.busy }
            assertEquals(
                2,
                model.state.value.diagnostics
                    ?.pending,
            )
            compose.onNodeWithText("Done").performClick()
            click("Review past commitments")
            compose.waitUntil(10_000) { model.state.value.history != null && !model.state.value.busy }
            selectHistoryItem()
            compose.onNodeWithText("Cancel").performClick()
            assertTrue(!fixture.imported.get())
            click("Review past commitments")
            compose.waitUntil(10_000) { model.state.value.history != null && !model.state.value.busy }
            selectHistoryItem()
            compose.onNodeWithText("Add to inbox (1)").performClick()
            compose.waitUntil(10_000) { fixture.imported.get() && !model.state.value.busy }
            assertTrue(model.state.value.history == null)
        }
    }

    @Test fun localFixtureCanReadSnoozeUndoAndRefresh() {
        val args = InstrumentationRegistry.getArguments()
        val endpoint = args.getString("gaiaInsightFixtureApi").orEmpty()
        val id = args.getString("gaiaInsightFixtureId").orEmpty()
        assumeTrue(endpoint.startsWith("http://127.0.0.1:") && id.isNotBlank())
        val model = insightModel(endpoint)
        compose.setContent {
            GaiaTheme {
                Surface(Modifier.fillMaxSize()) {
                    InsightsScreen(model, InsightDestination(id = id)) { _, _ -> }
                }
            }
        }
        compose.waitUntil(20_000) {
            !model.state.value.busy &&
                model.state.value.detail
                    ?.id == id
        }
        val item = requireNotNull(model.state.value.detail)
        val marker = args.getString("gaiaInsightFixtureMarker") ?: "GAIA Android acceptance"
        assertTrue(marker.isNotBlank() && item.summary.contains(marker))
        assertTrue(item.evidence.any { it.excerpt.contains(marker) })
        if (args.getString("gaiaInsightFixtureReview") == "true") {
            assertTrue("allow_checklist_refresh" in item.actions)
            click("Preview draft")
            compose.waitUntil(10_000) { model.state.value.preview != null && !model.state.value.busy }
            compose.onNodeWithText("Confirm").performClick()
            compose.waitUntil(10_000) { model.state.value.receipt != null && !model.state.value.busy }
            val receipt = requireNotNull(model.state.value.receipt)
            assertTrue(receipt.summary.contains(marker))
            compose.onNodeWithText("Done").performClick()
            click("Review evidence")
            compose.waitUntil(10_000) { model.state.value.detail != null && !model.state.value.busy }
        }
        click("More options")
        compose.onNodeWithText("Snooze for 1 hour").performClick()
        compose.waitUntil(15_000) { !model.state.value.busy && model.state.value.detail == null && model.state.value.error == null }
        compose.runOnIdle { model.onAction(InsightsAction.Open(id)) }
        compose.waitUntil(15_000) {
            model.state.value.detail
                ?.state == "snoozed" &&
                !model.state.value.busy
        }
        compose.runOnIdle {
            val entry = requireNotNull(model.state.value.detail)
            model.onAction(InsightsAction.Respond(entry.id, entry.revision, InsightFeedback.Undo))
        }
        compose.waitUntil(15_000) {
            !model.state.value.busy &&
                model.state.value.items
                    .any { it.id == id && it.state == "active" }
        }
        compose.onNodeWithContentDescription("Insight settings").performClick()
        compose.waitUntil(10_000) { model.state.value.settingsOpen && !model.state.value.busy }
        click("Check activity")
        compose.waitUntil(15_000) { model.state.value.diagnostics != null && !model.state.value.busy }
        compose.onNodeWithText("Done").performClick()
        click("Review past commitments")
        compose.waitUntil(15_000) { model.state.value.history != null && !model.state.value.busy }
        compose.runOnIdle { model.onAction(InsightsAction.Back) }
        assertTrue(model.state.value.history == null)
    }

    private fun selectHistoryItem() {
        compose.onNode(hasScrollAction() and hasAnyAncestor(isDialog())).performScrollToNode(hasText("Preview tags"))
        compose.onNodeWithText("Preview tags").performClick()
    }

    private fun click(text: String) {
        compose.onAllNodes(hasScrollAction()).onLast().performScrollToNode(hasText(text))
        compose.onNodeWithText(text).performScrollTo().performClick()
    }
}

private val fixtureJson = Json { ignoreUnknownKeys = true }

internal fun insightModel(
    url: String,
    client: OkHttpClient = OkHttpClient(),
): InsightsViewModel {
    val retrofit =
        Retrofit
            .Builder()
            .baseUrl(url)
            .client(client)
            .addConverterFactory(fixtureJson.asConverterFactory("application/json".toMediaType()))
            .build()
    val api = retrofit.create(InsightApi::class.java)
    val events =
        object : UserEventRepository {
            override val events = emptyFlow<UserEvent>()
            override val connected = emptyFlow<Boolean>()
        }
    val push =
        object : PushRegistrationCoordinator {
            override val state = MutableStateFlow(PushRegistrationState())

            override fun start() = Unit

            override suspend fun sync() = Unit

            override suspend fun onNewToken(token: String) = Unit
        }
    val repository = NetworkInsightRepository(api)
    val discussion = NetworkInsightDiscussion(retrofit.create(GaiaApi::class.java), repository, { "test" }, { 1L }) { true }
    return InsightsViewModel(repository, events, push, discussion)
}

internal class InsightFixture(
    pushEnabled: Boolean = false,
    private val reviews: Boolean = false,
) : Dispatcher() {
    val push = AtomicBoolean(pushEnabled)
    val voice = AtomicBoolean()
    val deliveryPaused = AtomicBoolean()
    val available = AtomicBoolean(true)
    val running = AtomicBoolean(true)
    val paused = AtomicBoolean()
    val imported = AtomicBoolean()
    val watcher = AtomicBoolean()
    val executed = AtomicBoolean()
    val snoozed = AtomicBoolean()
    private val expires =
        java.time.Instant
            .now()
            .plusSeconds(86400)
            .toString()
    val insight =
        """
        {"id":"i1","revision":3,"kind":"commitment","title":"Review the Android release","summary":"The dependency cleared.",
        "why":"The blocker merged today.","classification":"verified","state":"active","urgent":false,"read":true,
        "createdAt":"2026-12-11T14:00:00Z","verifiedAt":"2026-12-12T09:00:00Z","expiresAt":"$expires",
        "evidence":[{"label":"Call","source":"memory","excerpt":"Review the release after the merge.",
        "observedAt":"2026-12-11T14:00:00Z","conversationId":"call-1","messageId":"msg-1"}],"actions":["investigate","create_watcher"]}
        """.trimIndent()

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.path?.removePrefix("/api/v1/me/insights")
        val body =
            when (path) {
                "/status" ->
                    """
                {"available":${available.get()},"running":${running.get()},"shadow":false,"modelEnabled":false,"actionsEnabled":true,
                 "notificationsEnabled":${!deliveryPaused.get()},"voiceEnabled":${!deliveryPaused.get()},
                 "reviewEnabled":$reviews, "serverTime":"2026-12-12T09:00:00Z"}
            """
                "/preferences" -> preferences(request)
                "/diagnostics" ->
                    """
                    {"pending":2,"staleLease":false,"modelRequests":1,"interruptions":0,
                    "sources":[{"source":"memory","status":"current","checkedAt":"2026-12-12T09:00:00Z"}]}
                    """
                "/history/preview" ->
                    """
                    {"previewId":"batch","expiresAt":"$expires","items":[
                    {"id":"a","title":"Preview tags","summary":"Collect the tags.","source":"memory","observedAt":"2026-12-12T09:00:00Z"},
                    {"id":"b","title":"Review keys","summary":"Check the keys.","source":"memory","observedAt":"2026-12-12T09:00:00Z"}]}
                    """
                "/history/import" -> importReceipt(request)
                "/api/v1/notifications?includeArchived=false&limit=100" ->
                    """
                    {"notifications":[{"id":"pi-test-notice","type":"insight.available","title":"Private title","preview":"Private text",
                    "read":false,"archived":false,"priority":"normal","createdAt":"2026-12-12T09:00:00Z",
                    "action":{"type":"open_insight","targetId":"i1","href":"/insights/i1"}}]}
                    """
                "/sources?destinationsOnly=true" -> """{"sources":[]}"""
                "/sources" ->
                    """
                    {"sources":[
                        {"id":"memory","label":"Saved memory","kind":"memory","description":"Review newly saved commitments."},
                        {"id":"project:p1","label":"Android release","kind":"project","description":"Allow checks in this project."},
                        {"id":"assistant:a1","label":"Atlas","kind":"assistant","description":"Keep this assistant’s updates separate."}
                    ]}
                    """
                "" -> if (snoozed.get()) """{"items":[]}""" else """{"items":[$insight]}"""
                "/i1" -> if (push.get()) insight.replace("\"read\":true", "\"read\":false") else insight
                "/i1/actions/preview" -> {
                    watcher.set(request.body.readUtf8().contains("create_watcher"))
                    """
                {"id":"preview","title":"Review","description":"Inspect the checks.","expiresAt":"2099-01-01T00:00:00Z",
                "requiresApproval":true}
            """
                }
                "/i1/actions" -> {
                    executed.set(request.body.readUtf8().contains("previewId"))
                    """{"status":"started","summary":"Review the watcher in chat.","conversationId":"review-1","runId":"run-1"}"""
                }
                "/i1/feedback" -> {
                    snoozed.set(request.body.readUtf8().contains("snooze"))
                    insight.replace("active", "snoozed")
                }
                else -> return MockResponse().setResponseCode(404)
            }
        return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
    }

    private fun importReceipt(request: RecordedRequest): String {
        val sent = fixtureJson.parseToJsonElement(request.body.readUtf8())
        val expected = fixtureJson.parseToJsonElement("""{"revision":0,"previewId":"batch","ids":["a"]}""")
        imported.set(sent == expected)
        return """{"imported":1}"""
    }

    private fun preferences(request: RecordedRequest): String {
        if (request.method == "PATCH") {
            val body = request.body.readUtf8()
            if ("\"paused\":true" in body) paused.set(true)
            if ("\"voice\":false" in body) voice.set(false)
            if ("\"push\":false" in body) push.set(false)
        }
        return """
        {"enabled":true,"paused":${paused.get()},"revision":0,"level":"balanced","categories":["commitment"],"sources":["memory"],
         "timeZone":"UTC","quietStart":"22:00","quietEnd":"08:00","dailyLimit":3,"voice":${voice.get()},"personalize":false,
         "model":false,"investigate":true,"toast":false,"push":${push.get()},"semantic":false}
        """
    }
}
