package com.gaiaframework.gaia

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkMemoryRepository
import com.gaiaframework.gaia.core.data.features.NetworkProjectsRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.domain.features.MemoryRepository
import com.gaiaframework.gaia.core.model.LearnedMemoryPage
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
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun freshDefaultAndBackgroundLearningStayIndependentWhenReopened() {
        val repository = SettingsRepository()
        val project =
            com.gaiaframework.gaia.core.model
                .Project("scope-id", "Calendar fixture", "", "project-only", false, 1, null)
        var model by mutableStateOf(MemoryViewModel(repository) { listOf(project) })
        compose.setContent { GaiaTheme { MemoryScreen(model) } }
        compose.waitUntil(10000) { model.state.value.freshDefault != null }
        val switches = compose.onAllNodes(isToggleable())
        switches[0].performScrollTo().assertIsOff().performClick()
        compose.waitUntil(10000) { model.state.value.freshDefault == true }
        switches[0].assertIsOn()
        switches[1].performScrollTo().assertIsOff().performClick()
        switches[1].assertIsOn()
        val organize = compose.onNodeWithText("Organize now")
        organize.performScrollTo().performClick()
        compose.onNodeWithText("Personal · No pending memories.").assertExists()
        compose.onNodeWithContentDescription("Memory scope").performScrollTo().performClick()
        compose.onNodeWithText("Calendar fixture").performClick()
        organize.performScrollTo().performClick()
        compose.onNodeWithText("Calendar fixture · 2 pending memories prioritized.").assertExists()
        compose.runOnIdle { model = MemoryViewModel(repository) { listOf(project) } }
        compose.waitUntil(10000) { model.state.value.freshDefault == true }
        switches[0].assertIsOn()
        switches[1].assertIsOn()
        switches[0].performScrollTo().performClick()
        switches[0].assertIsOff()
        switches[1].assertIsOn()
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
                .addConverterFactory(Json { ignoreUnknownKeys = true }.asConverterFactory("application/json".toMediaType()))
                .build()
        val model =
            MemoryViewModel(
                NetworkMemoryRepository(api.create(MemoryApi::class.java)),
                NetworkProjectsRepository(api.create(ProjectsApi::class.java)),
            )
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
        compose.setContent {
            GaiaTheme {
                SignedInShell(null, {}) { route, stack, _ ->
                    if (route == GaiaRoute.Memory) {
                        MemoryScreen(model)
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
        val scope = compose.onNodeWithContentDescription("Memory scope")
        scope.performScrollTo().performClick()
        compose.onNodeWithText("Orchid observatory").performClick()
        compose.onNodeWithText("Organize now").performScrollTo().performClick()
        compose.waitUntil(10000) {
            model.state.value.organizeStatus
                ?.contains("Orchid observatory") == true
        }
        capture("android-organize")
        compose.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Prefers paper checklists", substring = true))
        capture("android-stored")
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
                .addConverterFactory(Json { ignoreUnknownKeys = true }.asConverterFactory("application/json".toMediaType()))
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

    private class SettingsRepository : MemoryRepository {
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

        override suspend fun learnedMemories(cursor: String?) = LearnedMemoryPage(emptyList(), null)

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

        override suspend fun clear() = error("Unexpected clear")
    }
}
