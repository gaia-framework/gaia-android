package com.gaiaframework.gaia

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.data.features.NetworkAssistantRepository
import com.gaiaframework.gaia.core.data.features.NetworkIdentityRepository
import com.gaiaframework.gaia.core.data.features.NetworkProjectsRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.ProjectDraft
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.IdentityApi
import com.gaiaframework.gaia.core.network.ProjectsApi
import com.gaiaframework.gaia.core.ui.LocalNavigationGuard
import com.gaiaframework.gaia.core.ui.NavigationGuard
import com.gaiaframework.gaia.core.ui.NavigationRequest
import com.gaiaframework.gaia.feature.assistants.AssistantsScreen
import com.gaiaframework.gaia.feature.assistants.AssistantsViewModel
import com.gaiaframework.gaia.feature.chats.ChatsUiState
import com.gaiaframework.gaia.feature.chats.ConversationTimeline
import com.gaiaframework.gaia.feature.memory.identity.IdentityScreen
import com.gaiaframework.gaia.feature.memory.identity.IdentityViewModel
import com.gaiaframework.gaia.feature.projects.ProjectsScreen
import com.gaiaframework.gaia.feature.projects.ProjectsViewModel
import com.gaiaframework.gaia.feature.settings.SettingsContent
import com.gaiaframework.gaia.feature.settings.SettingsUiState
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean

private val identityTestJson = Json { ignoreUnknownKeys = true }

class AdaptiveIdentityPresentationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Before fun useAppSystemBars() {
        compose.activityRule.scenario.onActivity { it.enableEdgeToEdge() }
    }

    @Test fun builtInJournalAndCorrectionSource() = exerciseFixture(null)

    @Test fun namedJournalAndCorrectionSource() = exerciseFixture("atlas")

    private fun exerciseFixture(assistantId: String?) {
        val path = if (assistantId == null) "/me/identity" else "/assistants/$assistantId/identity"
        val title = if (assistantId == null) "GAIA" else "Atlas"
        val reflection = "I tend to leave more space during evening calls."
        val journal =
            """
            {"entries":[{
                "id":"r","kind":"reflection","content":"$reflection","author":"identity","conversationId":"voice-call",
                "messageId":"source","projectId":null,"evidence":"The slower pauses sounded more like you.",
                "occurredAt":"2026-11-01T01:00:00Z","recordedAt":"2026-11-02T01:00:00Z","revision":1,"retired":false,"pinned":false
            }]}
            """.trimIndent()
        val linked = JSONObject(journal).getJSONArray("entries").getJSONObject(0).put("id", "linked")
        val edited = AtomicBoolean()
        val paused = AtomicBoolean()
        val consentRemoved = AtomicBoolean()
        MockWebServer().use { server ->
            server.dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        val body =
                            when (request.path?.substringBefore('?')) {
                                "/api/v1$path" -> {
                                    if (paused.get() && request.method == "PUT") {
                                        val input = JSONObject(request.body.readUtf8())
                                        consentRemoved.set(input.getString("mode") == "off" && input.getInt("revision") == 2)
                                    }
                                    val mode = if (consentRemoved.get()) "off" else "learn"
                                    """{"mode":"$mode","available":${!paused.get()},"learningAvailable":${!paused.get()},"revision":2}"""
                                }
                                "/api/v1$path/journal", "/api/v1$path/profile" -> journal
                                "/api/v1$path/journal/r/revisions" ->
                                    if (edited.get()) {
                                        val row = JSONObject(journal).getJSONArray("entries").getJSONObject(0)
                                        row.put("revision", 2).put("content", "A correction made on another device")
                                        """{"entries":[$row]}"""
                                    } else {
                                        journal
                                    }
                                "/api/v1$path/journal/linked/revisions" -> """{"entries":[$linked]}"""
                                "/api/v1$path/journal/linked" -> """{"related":[],"actions":[]}"""
                                "/api/v1$path/changes" -> """{"entries":[]}"""
                                "/api/v1$path/journal/r/impact", "/api/v1$path/journal/impact" ->
                                    """{"entries":1,"derivedEntries":2,"sharedLessons":3}"""
                                "/api/v1$path/journal/r" -> """{"related":[{"relation":"supports","entry":$linked}],"actions":[]}"""
                                "/api/v1$path/reflect" -> """{"queued":1}"""
                                "/api/v1/projects" -> "[]"
                                "/api/v1/assistants/atlas" -> """{"assistant":{"id":"atlas","name":"Atlas"}}"""
                                else -> return MockResponse().setResponseCode(404)
                            }
                        return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
                    }
                }
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val model = model("http://127.0.0.1:${server.port}/api/v1/")
            var source: String? = null
            var navigatedUp = false
            val navigation = NavigationGuard { request -> navigatedUp = request == NavigationRequest.Back }
            compose.setContent {
                CompositionLocalProvider(LocalNavigationGuard provides navigation) {
                    IdentitySurface {
                        IdentityScreen(
                            assistantId,
                            title,
                            model,
                        ) { conversation, message -> source = "$conversation/$message" }
                    }
                }
            }
            compose.waitUntil(10000) { model.state.value.settings != null && !model.state.value.busy }
            assertTrue(!model.state.value.error)
            compose.onNodeWithText("$title identity").assertExists()
            captureIfRequested(if (assistantId == null) "overview" else "named-overview")
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Reflect now · Personal"))
            compose.onNodeWithText("Reflect now · Personal").performClick()
            compose.waitUntil(10000) { model.state.value.queued == 1 }
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(0)
            compose.onNodeWithText("Journal").performClick()
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(reflection))
            captureIfRequested(if (assistantId == null) "journal" else "named-journal")
            compose.onNodeWithText(reflection).performClick()
            compose.onNodeWithText("Supporting experience").assertExists()
            captureIfRequested(if (assistantId == null) "builtin" else "named")
            compose.onNodeWithText("Forget").performScrollTo().performClick()
            compose.onNodeWithText("Dependent entries affected · 2").assertExists()
            compose.onNodeWithText("Shared lessons affected · 3").assertExists()
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText("Open source message").performScrollTo().performClick()
            compose.runOnIdle { assertEquals("voice-call/source", source) }
            compose.onNodeWithTag("identity-related-linked").performScrollTo().performClick()
            compose.waitUntil(10_000) {
                model.state.value.detail
                    ?.id == "linked" &&
                    !model.state.value.busy
            }
            edited.set(true)
            compose.onNodeWithText("Back").performScrollTo().performClick()
            compose.waitUntil(10_000) {
                model.state.value.detail
                    ?.id == "r" &&
                    !model.state.value.busy
            }
            assertEquals(
                2L,
                model.state.value.detail
                    ?.revision,
            )
            assertEquals(
                "A correction made on another device",
                model.state.value.detail
                    ?.content,
            )
            compose.onNodeWithText("Back").performScrollTo().performClick()
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(0)
            compose.onNodeWithText("Overview").performClick()
            paused.set(true)
            compose.runOnIdle { model.refresh() }
            compose.waitUntil(10000) {
                model.state.value.settings
                    ?.available == false &&
                    !model.state.value.busy
            }
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Turn off adaptive identity"))
            compose.onNodeWithText("Turn off adaptive identity").performClick()
            compose.waitUntil(10_000) {
                model.state.value.settings
                    ?.mode == com.gaiaframework.gaia.core.model.IdentityMode.OFF
            }
            assertTrue(consentRemoved.get())
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(0)
            compose.onNodeWithContentDescription("Navigate up").performClick()
            compose.runOnIdle { assertTrue(navigatedUp) }
        }
    }

    @Test fun settingsLayoutReference() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("gaiaIdentityScreens") == "true")
        compose.setContent {
            IdentitySurface {
                SettingsContent(
                    SettingsUiState(isLoading = false),
                    {},
                )
            }
        }
        compose.onNodeWithText("Settings").assertExists()
        captureIfRequested("reference-settings")
    }

    @Test fun assistantsLayoutReference() {
        val args = InstrumentationRegistry.getArguments()
        val port = args.getString("gaiaIdentityPort")?.toIntOrNull()
        assumeTrue(port != null && args.getString("gaiaIdentityScreens") == "true")
        val api = retrofit("http://127.0.0.1:$port/api/v1/", args.getString("gaiaIdentityToken"))
        val assistants =
            AssistantsViewModel(
                NetworkAssistantRepository(api.create(AssistantApi::class.java)),
            )
        compose.setContent {
            IdentitySurface {
                AssistantsScreen({}, assistants)
            }
        }
        compose.waitUntil(10000) {
            assistants.state.value.items
                .isNotEmpty() &&
                !assistants.state.value.loading
        }
        captureIfRequested("reference-assistants")
    }

    @Test fun seededLocalBackendJournal() {
        val arguments = InstrumentationRegistry.getArguments()
        val port = arguments.getString("gaiaIdentityPort")?.toIntOrNull()
        assumeTrue("Requires a disposable loopback backend", port != null && port in 1..65535)
        val token = requireNotNull(arguments.getString("gaiaIdentityToken"))
        val assistantId = arguments.getString("gaiaIdentityAssistant")
        val model = model("http://127.0.0.1:$port/api/v1/", token)
        val api = retrofit("http://127.0.0.1:$port/api/v1/", token)
        val conversations = NetworkConversationRepository(api.create(GaiaApi::class.java), api.create(AssistantApi::class.java))
        compose.setContent {
            var source by remember { mutableStateOf<Pair<String, String>?>(null) }
            IdentitySurface {
                val target = source
                if (target == null) {
                    IdentityScreen(assistantId, "GAIA", model) { chat, message -> source = chat to message }
                } else {
                    var chat by remember(
                        target,
                    ) {
                        mutableStateOf(
                            ChatsUiState(selectedConversationId = target.first, sourceMessageId = target.second, isLoadingMessages = true),
                        )
                    }
                    LaunchedEffect(target) {
                        chat =
                            chat.copy(messages = conversations.messages(target.first, true), isLoadingMessages = false)
                    }
                    ConversationTimeline(chat, 0, {}, {})
                }
            }
        }
        compose.waitUntil(15000) { model.state.value.settings != null && !model.state.value.busy }
        assertTrue(
            model.state.value.journal
                .isNotEmpty(),
        )
        captureIfRequested("live-overview")
        if (arguments.getString("gaiaIdentityLayout") == "wide") {
            val tendencies = compose.onNodeWithText("Current tendencies").fetchSemanticsNode().boundsInRoot
            val controls = compose.onNodeWithText("Identity settings").fetchSemanticsNode().boundsInRoot
            assertTrue("Expanded overview must place settings beside the profile", controls.left > tendencies.right)
        }
        val worker =
            model.state.value.settings
                ?.worker
        if (worker != null) {
            compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Reflection worker · " + worker.status))
            compose.onNodeWithText("Refresh worker status").performScrollTo().performClick()
            compose.waitUntil(10000) { !model.state.value.busy }
            captureIfRequested("live-worker")
        }
        inspectPicker("Destination", "live-destination-picker")
        inspectPicker("Adaptive identity", "live-mode-picker")
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToIndex(0)
        compose.onNodeWithText("Journal").performClick()
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Reset entire journal"))
        compose.onNodeWithText("Reset entire journal").performClick()
        compose.waitUntil(
            10000,
        ) { compose.onAllNodes(hasText("Shared lessons affected", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        val affected = kotlinx.coroutines.runBlocking { model.impact(null) }.affectedTendencies
        if (affected.isNotEmpty()) {
            compose.onNodeWithText("• " + affected.first().content).performScrollTo().assertIsDisplayed()
            captureIfRequested("live-tendencies")
        }
        compose.onNodeWithText("Cancel").performClick()
        val requested = arguments.getString("gaiaIdentityExpectedEntryId")
        val first =
            model.state.value.journal
                .first { requested == null || requested == it.id }
        arguments.getString("gaiaIdentityExpectedRevision")?.let { assertEquals(it.toLong(), first.revision) }
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText(first.content))
        captureIfRequested("live-journal")
        if (arguments.getString("gaiaIdentityLayout") == "wide") {
            val pair =
                model.state.value.journal
                    .take(
                        2,
                    ).map { compose.onNodeWithTag("identity-card-" + it.id).fetchSemanticsNode().boundsInRoot }
            assertTrue("Expanded journal must use separate columns", pair[0].right < pair[1].left)
        }
        compose.onNodeWithText(first.content).performClick()
        compose.onNodeWithText(first.evidence).assertExists()
        if (model.state.value.revisions.size > 1) {
            model.state.value.revisions.forEach { revision ->
                val label =
                    when (revision.author) {
                        "owner" -> "Owner edit"
                        "shared" -> "Shared lesson"
                        else -> "Identity"
                    }
                val version = hasTestTag("identity-version-" + revision.revision)
                compose.onNode(hasAnyAncestor(version) and hasText("$label · ", substring = true)).performScrollTo().assertIsDisplayed()
            }
            captureIfRequested("live-revision-authors")
        }
        if (model.state.value.supporting
                ?.actions
                ?.isNotEmpty() == true
        ) {
            compose.onNodeWithText("Action receipts").performScrollTo()
            compose.onNodeWithTag("identity-version-" + first.revision).performScrollTo()
            captureIfRequested("live-evidence-history")
        }
        compose.onNodeWithText("Back").performScrollTo()
        captureIfRequested("live")
        compose.onNodeWithText("Forget").performScrollTo().performClick()
        compose.waitUntil(
            10000,
        ) { compose.onAllNodes(hasText("Journal entries to remove", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Forget entry").assertExists()
        captureIfRequested("live-impact")
        compose.onNodeWithText("Cancel").performClick()
        val related =
            model.state.value.supporting
                ?.related
                ?.firstOrNull()
        if (related != null) {
            compose.onNodeWithTag("identity-related-" + related.entry.id).performScrollTo().assertIsDisplayed()
            captureIfRequested("live-evidence-links")
            compose.onNodeWithTag("identity-related-" + related.entry.id).performClick()
            compose.waitUntil(10000) {
                model.state.value.detail
                    ?.id == related.entry.id &&
                    !model.state.value.busy
            }
            captureIfRequested("live-related")
            compose.onNodeWithText("Back").performScrollTo().performClick()
            compose.waitUntil(10000) {
                model.state.value.detail
                    ?.id == first.id &&
                    !model.state.value.busy
            }
        }
        compose.onNodeWithText("Open source message").performScrollTo().performClick()
        compose.waitUntil(15000) { compose.onAllNodes(hasText("Cited source message")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Cited source message").assertIsDisplayed()
        val savedSource =
            kotlinx.coroutines.runBlocking { conversations.messages(first.conversationId, true) }.single { it.id == first.messageId }
        val wording = savedSource.content.firstNotNullOf { it.text?.takeIf(String::isNotBlank) }.take(24)
        compose.waitUntil(10000) { compose.onAllNodes(hasText(wording, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        captureIfRequested("live-source")
    }

    @Test fun tightenExistingProject() {
        val bridge = InstrumentationRegistry.getArguments().getString("nativeVoiceBridge")
        assumeTrue("Requires a disposable loopback backend", bridge != null)
        kotlinx.coroutines.runBlocking {
            val connection = NativeAcceptanceConnection.create(checkNotNull(bridge))
            val repository = NetworkProjectsRepository(connection.retrofit.create(ProjectsApi::class.java))
            val initial = repository.save(null, ProjectDraft("Android isolation check " + java.util.UUID.randomUUID(), "", "default", null))
            try {
                val model = ProjectsViewModel(repository)
                compose.setContent { IdentitySurface { ProjectsScreen(model, {}, {}, { _, _ -> }) } }
                compose.waitUntil(15000) {
                    !model.state.value.busy &&
                        model.state.value.projects
                            .any { it.id == initial.id }
                }
                compose.runOnIdle { model.select(initial.id) }
                compose.waitUntil(15000) {
                    model.state.value.current
                        ?.id == initial.id &&
                        !model.state.value.busy
                }
                compose.onNodeWithText("Settings").performClick()
                compose.onNodeWithText("Memory: Default").performScrollTo().performClick()
                compose.onNodeWithText("Project-only").performClick()
                compose.onNodeWithText("Saving makes this project permanently project-only.").assertExists()
                compose.onNodeWithText("Save").performClick()
                compose.waitUntil(15000) {
                    model.state.value.current
                        ?.memoryMode == "project-only"
                }
                val saved = repository.list().single { it.id == initial.id }
                assertTrue(saved.revision > initial.revision)
                assertEquals("project-only", saved.memoryMode)
                val stale = runCatching { repository.save(initial, ProjectDraft(initial.name, "", "project-only", null)) }.exceptionOrNull()
                assertEquals(409, (stale as retrofit2.HttpException).code())
            } finally {
                repository.delete(initial.id)
                connection.close()
            }
        }
    }

    private fun model(
        endpoint: String,
        token: String? = null,
    ): IdentityViewModel {
        val api = retrofit(endpoint, token)
        return IdentityViewModel(
            NetworkIdentityRepository(api.create(IdentityApi::class.java)),
            NetworkProjectsRepository(api.create(ProjectsApi::class.java)),
            NetworkAssistantRepository(api.create(AssistantApi::class.java)),
        )
    }

    private fun retrofit(
        endpoint: String,
        token: String?,
    ): Retrofit {
        val client = OkHttpClient.Builder()
        if (token != null) {
            client.addInterceptor { chain ->
                chain.proceed(
                    chain
                        .request()
                        .newBuilder()
                        .header("Authorization", "Bearer $token")
                        .build(),
                )
            }
        }
        return Retrofit
            .Builder()
            .baseUrl(endpoint)
            .client(client.build())
            .addConverterFactory(identityTestJson.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    @Composable
    private fun IdentitySurface(content: @Composable () -> Unit) {
        GaiaTheme {
            Surface(modifier = Modifier.fillMaxSize()) {
                Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) { content() }
            }
        }
    }

    private fun inspectPicker(
        label: String,
        screenshot: String,
    ) {
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(
            androidx.compose.ui.test
                .hasTestTag("choice-picker-$label"),
        )
        compose.onNodeWithTag("choice-picker-$label").performClick()
        compose.onNodeWithTag("choice-dialog-$label").assertExists()
        captureIfRequested(screenshot)
        compose.onNodeWithContentDescription("Close $label picker").performClick()
    }

    private fun captureIfRequested(suffix: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        if (InstrumentationRegistry.getArguments().getString("gaiaIdentityScreens") != "true") return
        compose.waitForIdle()
        // Compose can be idle while the platform dialog window is still fading in.
        instrumentation.uiAutomation.waitForIdle(450, 3_000)
        android.os.SystemClock.sleep(450)
        val fd = instrumentation.uiAutomation.executeShellCommand("screencap -p /sdcard/Download/gaia-identity-$suffix.png")
        android.os.ParcelFileDescriptor
            .AutoCloseInputStream(fd)
            .use { it.readBytes() }
    }
}
