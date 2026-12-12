package com.gaiaframework.gaia

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkMemoryRepository
import com.gaiaframework.gaia.core.data.features.NetworkProjectsRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.features.MemoryRepository
import com.gaiaframework.gaia.core.model.ConversationRecallPreference
import com.gaiaframework.gaia.core.model.LearnedMemory
import com.gaiaframework.gaia.core.model.LearnedMemoryPage
import com.gaiaframework.gaia.core.model.MemoryEvidence
import com.gaiaframework.gaia.core.model.MemoryLearningPreference
import com.gaiaframework.gaia.core.model.MemoryPage
import com.gaiaframework.gaia.core.network.MemoryApi
import com.gaiaframework.gaia.core.network.ProjectsApi
import com.gaiaframework.gaia.feature.memory.MemoryScreen
import com.gaiaframework.gaia.feature.memory.MemoryViewModel
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.Rule
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class MemorySettingsPresentationTest {
    private val json = Json { ignoreUnknownKeys = true }

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun freshDefaultAndBackgroundLearningStayIndependentWhenReopened() {
        val repository = SettingsRepository()
        val project =
            com.gaiaframework.gaia.core.model
                .Project("scope-id", "Calendar fixture", "", "project-only", false, 1, null)
        var model by mutableStateOf(MemoryViewModel(repository) { listOf(project) })
        var openedIdentity = false
        compose.setContent { GaiaTheme { MemoryScreen(model, onOpenIdentity = { openedIdentity = true }) } }
        compose.waitUntil(10000) { model.state.value.freshDefault != null }
        val switches = compose.onAllNodes(isToggleable())
        switches[0].performScrollTo().assertIsOff().performClick()
        compose.waitUntil(10000) { model.state.value.freshDefault == true }
        switches[0].assertIsOn()
        switches[1].performScrollTo().assertIsOff().performClick()
        switches[1].assertIsOn()
        switches[2].performScrollTo().assertIsOn().performClick()
        compose.waitUntil(10000) { model.state.value.historyOff && !model.state.value.learningBusy }
        compose.onNodeWithText("Turn on Reference conversation history to use learned memories.").assertExists()
        switches[1].assertIsOn()
        switches[2].performScrollTo().assertIsOff().performClick()
        compose.waitUntil(10000) { model.state.value.canOrganize && !model.state.value.learningBusy }
        val organize = compose.onNodeWithText("Organize now")
        organize.performScrollTo().performClick()
        compose.onNodeWithText("Personal · No pending memories.").assertExists()
        compose.onNodeWithContentDescription("Memory scope").performScrollTo().performClick()
        compose.onNodeWithText("Calendar fixture").performClick()
        organize.performScrollTo().performClick()
        compose.onNodeWithText("Calendar fixture · 2 pending memories prioritized.").assertExists()
        val list = compose.onAllNodes(hasScrollAction()).onFirst()
        list.performScrollToNode(hasText("View GAIA’s identity"))
        compose.onNodeWithText("View GAIA’s identity").performScrollTo().performClick()
        compose.runOnIdle { check(openedIdentity) }
        list.performScrollToNode(hasText("Chat preferences"))
        compose.runOnIdle { model = MemoryViewModel(repository) { listOf(project) } }
        compose.waitUntil(10000) { model.state.value.freshDefault == true }
        switches[0].assertIsOn()
        switches[1].assertIsOn()
        switches[0].performScrollTo().performClick()
        switches[0].assertIsOff()
        switches[1].assertIsOn()
    }

    @Test fun supportsEvidenceLinksAndCorrectionLimits() {
        val entry =
            LearnedMemory(
                id = "fact",
                kind = "procedural",
                state = "verified",
                quote = "Align the telescope on the roof.",
                verification = "Tracking held for ten minutes.",
                conversationId = "original",
                messageId = "message",
                projectId = null,
                observedAt = 1000,
                pinned = false,
                basis = "owner_statement",
                supersededAt = null,
                actionSummary = "",
                supportingEvidence = listOf(MemoryEvidence("context", "We used the roof.", "other", "previous", 999)),
            )
        val repository = SettingsRepository(listOf(entry))
        val model = MemoryViewModel(repository) { emptyList() }
        var source: Pair<String, String>? = null
        compose.setContent { GaiaTheme { MemoryScreen(model, onOpenSource = { chat, message -> source = chat to message }) } }
        compose.waitUntil(10000) { model.state.value.freshDefault != null }
        compose.onNodeWithText("Review learned memories").performScrollTo().performClick()
        val list = compose.onAllNodes(hasScrollAction()).onFirst()
        list.performScrollToNode(hasText("Procedure · Verified"))
        compose.onNodeWithText("Details and actions").performScrollTo().performClick()
        compose.onNodeWithText("Open supporting message").performScrollTo().performClick()
        org.junit.Assert.assertEquals("other" to "previous", source)
        compose.onNodeWithText("Correct").performScrollTo().performClick()
        compose.onNodeWithText("verify this procedure again", substring = true).assertExists()
        compose.onNodeWithText("Save correction").assertIsNotEnabled()
        compose.onNodeWithText("Correction").performScrollTo().performTextReplacement("  ${entry.quote}  ")
        compose.onNodeWithText("Save correction").assertIsNotEnabled()
        compose.onNodeWithText("Correction").performTextReplacement("Align the telescope in the field.")
        compose.onNodeWithText("Save correction").assertIsEnabled()
        compose.onNodeWithText("Correction").performScrollTo().performTextReplacement("x".repeat(1201))
        compose.onNodeWithText("1201 / 1200").assertExists()
        compose.onNodeWithText("Save correction").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performScrollTo().performClick()
        verifyForgetWarning()
        list.performScrollToNode(hasText("Clear all memories…"))
        compose.onNodeWithText("Clear all memories…").performScrollTo().performClick()
        compose.onNodeWithText("Clear all").performClick()
        compose.waitUntil(10000) {
            val current = model.state.value
            !current.busy && current.learned.isEmpty()
        }
        org.junit.Assert.assertEquals(1, repository.clearCount)
    }

    private fun verifyForgetWarning() {
        compose.onNodeWithText("Forget").performScrollTo().performClick()
        compose.onNodeWithText("Forget this learned memory?").assertExists()
        compose.onNodeWithText("the current version and earlier versions", substring = true).assertExists()
        compose.onNodeWithText("same evidence may also be removed", substring = true).assertExists()
        compose.onNodeWithText("conversation stays in your history", substring = true).assertExists()
        compose.onNodeWithText("Cancel").performClick()
    }

    @Test fun captureMemoryOnLoopback() {
        org.junit.Assume.assumeTrue(
            "Requires the seeded screenshot account",
            InstrumentationRegistry.getArguments().getString("gaiaMemoryScreens") == "true",
        )
        val port = InstrumentationRegistry.getArguments().getString("gaiaMemoryPort")?.toIntOrNull()
        org.junit.Assume.assumeTrue("Requires the local acceptance fixture", port != null && port in 1..65535)
        val client =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    chain.proceed(
                        chain
                            .request()
                            .newBuilder()
                            .header("Authorization", "Bearer simulator-fixture")
                            .build(),
                    )
                }.build()
        val api =
            Retrofit
                .Builder()
                .baseUrl("http://127.0.0.1:$port/api/v1/")
                .client(client)
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
        val model =
            MemoryViewModel(
                NetworkMemoryRepository(api.create(MemoryApi::class.java)),
                NetworkProjectsRepository(api.create(ProjectsApi::class.java)),
            )
        var openedSource: Pair<String, String>? = null
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent {
            GaiaTheme {
                SignedInShell(null, {}) { route, stack, _ ->
                    if (route == GaiaRoute.Memory) {
                        MemoryScreen(model, onOpenIdentity = {}, onOpenSource = { chat, message -> openedSource = chat to message })
                    } else {
                        androidx.compose.runtime.LaunchedEffect(Unit) { stack.add(GaiaRoute.Memory) }
                    }
                }
            }
        }
        compose.waitUntil(10000) {
            model.state.value.organizeProjects
                .any { it.name == "Orchid observatory" }
        }
        compose.onNodeWithContentDescription("Memory scope").assertExists()

        val inst = InstrumentationRegistry.getInstrumentation()

        fun capture(name: String) {
            compose.waitForIdle()
            android.os.SystemClock.sleep(350)
            require(name.matches(Regex("android-[a-z]+")))
            val fd = inst.uiAutomation.executeShellCommand("screencap -p /sdcard/Download/gaia-preview-$name.png")
            android.os.ParcelFileDescriptor
                .AutoCloseInputStream(fd)
                .use { it.readBytes() }
        }
        capture("android-overview")
        if (InstrumentationRegistry.getArguments().getString("gaiaMemoryRecall") == "true") {
            val history = compose.onAllNodes(isToggleable())[2]
            history.performScrollTo().assertIsOn().performClick()
            compose.waitUntil(10000) { model.state.value.historyOff && !model.state.value.learningBusy }
            compose.onNodeWithText("Turn on Reference conversation history to use learned memories.").assertExists()
            capture("android-paused")
            history.performScrollTo().assertIsOff().performClick()
            compose.waitUntil(10000) { model.state.value.canOrganize && !model.state.value.learningBusy }
        }
        val scope = compose.onNodeWithContentDescription("Memory scope")
        scope.performScrollTo().performClick()
        compose.onNode(hasText("Orchid observatory") and hasClickAction()).performClick()
        compose.onNodeWithText("Organize now").performScrollTo().performClick()
        compose.waitUntil(10000) {
            model.state.value.organizeStatus
                ?.contains("Orchid observatory") == true
        }
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Review learned memories"))
        capture("android-organize")
        if (InstrumentationRegistry.getArguments().getString("gaiaMemoryProject") == "true") {
            val list = compose.onAllNodes(hasScrollAction()).onFirst()
            list.performScrollToNode(hasText("Check the lunar calendar", substring = true))
            compose.onNode(hasText("Orchid observatory") and !hasClickAction()).assertExists()
            capture("android-project")
        }
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Prefers paper checklists", substring = true))
        capture("android-stored")
        verifySavedSearch(model, ::capture)
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Review learned memories"))
        compose.onNodeWithText("Review learned memories").performClick()
        compose.waitUntil(10000) {
            model.state.value.learned
                .isNotEmpty()
        }
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(
            hasText(
                model.state.value.learned
                    .first()
                    .quote,
            ),
        )
        val details =
            compose
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasText("Details and actions"),
                ).onFirst()
        details.performScrollTo().performClick()
        compose.onNodeWithText("Forget").performScrollTo().performClick()
        compose.onNodeWithText("Forget this learned memory?").assertExists()
        capture("android-confirm")
        compose.onNodeWithText("Cancel").performClick()
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(
            hasText(
                model.state.value.learned
                    .first()
                    .quote,
            ),
        )
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToKey(
            "learned-" +
                model.state.value.learned
                    .first()
                    .id,
        )
        capture("android-learned")
        compose.onNodeWithText("Open source message").performScrollTo().performClick()
        val first =
            model.state.value.learned
                .first()
        org.junit.Assert.assertEquals(first.conversationId to first.messageId, openedSource)
    }

    private fun verifySavedSearch(
        model: MemoryViewModel,
        capture: (String) -> Unit,
    ) {
        val list = compose.onAllNodes(hasScrollAction()).onFirst()
        list.performScrollToNode(hasText("Search memories"))
        val search = compose.onNodeWithText("Search memories")
        search.performScrollTo().performClick()
        search.performTextReplacement("checklists")
        search.performImeAction()
        compose.waitUntil(10000) {
            val state = model.state.value
            !state.loading && state.items.isNotEmpty() && state.items.all { it.content.contains("checklists", ignoreCase = true) }
        }
        list.performScrollToNode(hasText("Prefers paper checklists", substring = true))
        compose.onNodeWithText("for “checklists”", substring = true).assertExists()
        compose.waitUntil(5000) {
            compose.runOnUiThread {
                val view = compose.activity.window.decorView
                ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == false
            }
        }
        search.assertIsNotFocused()
        capture("android-filtered")
        compose.onNodeWithContentDescription("Delete memory").performScrollTo().performClick()
        compose.onNodeWithText("Delete this memory?").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithContentDescription("Edit memory").performScrollTo().performClick()
        compose.onNode(hasText("Memory") and hasSetTextAction()).performTextReplacement("   ")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        list.performScrollToNode(hasText("Search memories"))
        list.performScrollToNode(hasText("Clear all memories…"))
        compose.onNodeWithText("Clear all memories…").performScrollTo().performClick()
        compose.onNodeWithText("Clear all memories?").assertExists()
        compose.onNodeWithText("saved and learned memories", substring = true).assertExists()
        compose.onNodeWithText("Personal and every project", substring = true).assertExists()
        capture("android-clear")
        compose.onNodeWithText("outside your search results", substring = true).assertExists()
        compose.onNodeWithText("Cancel").performClick()
        list.performScrollToNode(hasText("Search memories"))
        compose.onNodeWithContentDescription("Clear search").performScrollTo().performClick()
        compose.waitUntil(10000) {
            val current = model.state.value
            !current.loading && current.appliedQuery.isEmpty()
        }
    }

    @Test fun organizeBothScopesOnLoopback() {
        val port = InstrumentationRegistry.getArguments().getString("gaiaMemoryPort")?.toIntOrNull()
        org.junit.Assume.assumeTrue("Requires the local acceptance fixture", port != null && port in 1..65535)
        val client =
            OkHttpClient
                .Builder()
                .addInterceptor { chain ->
                    chain.proceed(
                        chain
                            .request()
                            .newBuilder()
                            .header("Authorization", "Bearer simulator-fixture")
                            .build(),
                    )
                }.build()
        val api =
            Retrofit
                .Builder()
                .baseUrl("http://127.0.0.1:$port/api/v1/")
                .client(client)
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
        val model =
            MemoryViewModel(
                NetworkMemoryRepository(api.create(MemoryApi::class.java)),
                NetworkProjectsRepository(api.create(ProjectsApi::class.java)),
            )
        compose.setContent { GaiaTheme { MemoryScreen(model) } }
        compose.waitUntil(10000) {
            model.state.value.organizeProjects
                .any { it.name == "Calendar fixture" }
        }
        val button = compose.onNodeWithText("Organize now")
        button.performScrollTo().performClick()
        compose.waitUntil(10000) { model.state.value.organizeStatus == "Personal · No pending memories." }
        compose.onNodeWithContentDescription("Memory scope").performScrollTo().performClick()
        compose.onNodeWithText("Calendar fixture").performClick()
        button.performScrollTo().performClick()
        compose.waitUntil(10000) { model.state.value.organizeStatus == "Calendar fixture · No pending memories." }
        compose.onNodeWithText("Calendar fixture · No pending memories.").assertExists()
    }

    private class SettingsRepository(
        val learned: List<LearnedMemory> = emptyList(),
    ) : MemoryRepository {
        private var recall = true

        override suspend fun recallPreference() = ConversationRecallPreference(recall, true)

        override suspend fun setRecallPreference(enabled: Boolean) = ConversationRecallPreference(enabled, true).also { recall = enabled }

        private var fresh = false
        private var learning = false

        override suspend fun chatDefault() = fresh

        override suspend fun setChatDefault(fresh: Boolean) = fresh.also { this.fresh = it }

        override suspend fun organize(projectId: String?) =
            if (projectId ==
                "scope-id"
            ) {
                2
            } else if (projectId == null) {
                0
            } else {
                error("Unexpected project")
            }

        override suspend fun learningPreference() = MemoryLearningPreference(learning, true)

        override suspend fun setLearning(enabled: Boolean): MemoryLearningPreference {
            learning = enabled
            return learningPreference()
        }

        override suspend fun learnedMemories(cursor: String?) = LearnedMemoryPage(learned, null)

        override suspend fun memories(
            query: String?,
            cursor: String?,
        ) = MemoryPage(emptyList(), 0, null)

        override suspend fun changeLearned(
            id: String,
            content: String?,
            pinned: Boolean?,
            state: String?,
        ) = error("Unexpected edit")

        override suspend fun forgetLearned(id: String) = error("Unexpected removal")

        override suspend fun update(
            id: String,
            content: String,
        ) = error("Unexpected edit")

        override suspend fun delete(id: String) = error("Unexpected removal")

        var clearCount = 0

        override suspend fun clear() {
            clearCount++
        }
    }
}
