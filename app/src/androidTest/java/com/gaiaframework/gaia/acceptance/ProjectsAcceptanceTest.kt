package com.gaiaframework.gaia

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkProjectsRepository
import com.gaiaframework.gaia.core.domain.features.ProjectsRepository
import com.gaiaframework.gaia.core.model.Project
import com.gaiaframework.gaia.core.model.ProjectDraft
import com.gaiaframework.gaia.core.network.ProjectsApi
import com.gaiaframework.gaia.core.network.auth.AccessTokenInterceptor
import com.gaiaframework.gaia.core.network.auth.SessionAuthenticator
import com.gaiaframework.gaia.core.network.di.ProjectsApiProviders
import com.gaiaframework.gaia.feature.projects.ProjectsScreen
import com.gaiaframework.gaia.feature.projects.ProjectsViewModel
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class ProjectsAcceptanceTest {
    @Test
    fun defaultAssistantCanBeInheritedOrExplicitlyOverridden() = runBlocking {
        val bridge = InstrumentationRegistry.getArguments().getString("gaiaProjectsBridge")
        assumeTrue(!bridge.isNullOrBlank())
        val connection = NativeAcceptanceConnection.create(requireNotNull(bridge))
        try {
            val api = connection.projectApi()
            val assistants =
                connection.retrofit.create(
                    com.gaiaframework.gaia.core.network.AssistantApi::class.java
                )
            val model = "openai/gpt-6-luna"
            val assistant =
                assistants.createAssistant(
                    com.gaiaframework.gaia.core.network.dto.CreateAssistantDto(
                        "Native fixture",
                        "Acceptance",
                        model,
                        "Be brief",
                        emptyList(),
                    )
                )
            val repository = NetworkProjectsRepository(api)
            val project =
                repository.save(
                    null,
                    com.gaiaframework.gaia.core.model.ProjectDraft(
                        "Restricted " + UUID.randomUUID(),
                        "Project instructions",
                        "project-only",
                        assistant.id,
                    ),
                )
            val inherited = repository.createChat(project.id, model, null)
            val ordinary = repository.createChat(project.id, model, "")
            val overridden = repository.createChat(project.id, model, assistant.id)
            val chats = api.chats().conversations.associateBy { it.id }
            assertEquals(assistant.id, chats.getValue(inherited).assistantId)
            assertEquals(null, chats.getValue(ordinary).assistantId)
            assertEquals(assistant.id, chats.getValue(overridden).assistantId)
            listOf(inherited, ordinary, overridden).forEach { repository.move(it, null) }
            repository.delete(project.id)
            assistants.deleteAssistant(assistant.id)
        } finally {
            connection.close()
        }
    }

    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun projectLifecycleAndContextUseAuthenticatedBackend() = runBlocking {
        val bridge = InstrumentationRegistry.getArguments().getString("gaiaProjectsBridge")
        assumeTrue(!bridge.isNullOrBlank())
        val connection = NativeAcceptanceConnection.create(requireNotNull(bridge))
        try {
            val repository = NetworkProjectsRepository(connection.projectApi())
            val settingsSaving = CompletableDeferred<Unit>()
            val releaseSettings = CompletableDeferred<Unit>()
            val chatCreated = CompletableDeferred<Unit>()
            val releaseChat = CompletableDeferred<Unit>()
            var failNextRefresh = false
            var failNextWrite = false
            fun checkWrite() {
                if (failNextWrite) {
                    failNextWrite = false
                    throw IOException("Connection interrupted")
                }
            }
            val vm =
                ProjectsViewModel(
                    object : ProjectsRepository by repository {
                        override suspend fun save(original: Project?, draft: ProjectDraft): Project {
                            if (original != null) {
                                settingsSaving.complete(Unit)
                                releaseSettings.await()
                            }
                            return repository.save(original, draft)
                        }

                        override suspend fun createChat(project: String, model: String, assistant: String?): String {
                            checkWrite()
                            val id = repository.createChat(project, model, assistant)
                            chatCreated.complete(Unit)
                            releaseChat.await()
                            return id
                        }

                        override suspend fun remember(project: String, content: String) {
                            checkWrite()
                            repository.remember(project, content)
                        }

                        override suspend fun move(chat: String, project: String?) {
                            checkWrite()
                            repository.move(chat, project)
                        }

                        override suspend fun list() =
                            if (failNextRefresh) {
                                failNextRefresh = false
                                throw IOException("Synthetic refresh failure")
                            } else {
                                repository.list()
                            }
                    }
                )
            val name = "Emulator " + UUID.randomUUID().toString().take(8)
            val opened = mutableListOf<String>()
            val exports = mutableListOf<Pair<String, String>>()
            fun attach() = compose.activityRule.scenario.onActivity { activity ->
                activity.setContent {
                    ProjectsScreen(
                        vm,
                        { route ->
                            check(!activity.isDestroyed) { "Navigation used the destroyed Activity" }
                            opened.add(route)
                        },
                        { project ->
                            vm.uploadFile(project) {
                                "device-notes.txt" to "Notes for this project".toByteArray()
                            }
                        },
                        { filename, bytes -> exports.add(filename to bytes.decodeToString()) },
                    )
                }
            }

            fun recreate() {
                compose.activityRule.scenario.recreate()
                attach()
            }

            attach()

            fun ready() {
                compose.waitUntil(15_000) { !vm.state.value.busy }
                assertEquals(null, vm.state.value.error)
            }

            fun click(label: String) = compose.onNodeWithText(label).performClick()

            fun expectDialogError() {
                compose.waitUntil(15_000) { vm.state.value.error != null && !vm.state.value.busy }
                val error = requireNotNull(vm.state.value.error)
                compose.onNode(
                    hasText(error) and hasAnyAncestor(isDialog()) and
                        SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
                ).assertIsDisplayed()
            }

            fun interruptWrite(button: String) {
                failNextWrite = true
                click(button)
                expectDialogError()
            }

            ready()
            click("New project")
            ready()
            compose.onNodeWithText("Name").performTextInput(name)
            recreate()
            compose.onNodeWithText(name).assertIsDisplayed()
            click("Save")
            ready()
            val project = repository.list().single { it.name == name }
            click("All projects")
            ready()
            val search = compose.onNodeWithText("Search projects")
            search.performTextInput(UUID.randomUUID().toString())
            compose.onNodeWithText("No matching projects.").assertIsDisplayed()
            search.performTextClearance()
            search.performTextInput(name.takeLast(8))
            click(name)
            ready()

            click("Settings")
            ready()
            compose.onNodeWithText("Project instructions").performTextInput("Retained instructions")
            recreate()
            compose.onNodeWithText("Retained instructions").assertIsDisplayed()
            click("Save")
            compose.waitUntil(15_000) { settingsSaving.isCompleted }
            compose.onNodeWithText("Name").assertIsNotEnabled()
            compose.onNodeWithText("Project instructions").assertIsNotEnabled()
            compose.onNodeWithText("Save").assertIsNotEnabled()
            compose.onNodeWithText("Cancel").assertIsNotEnabled()
            releaseSettings.complete(Unit)
            ready()
            assertEquals("Retained instructions", repository.list().single { it.id == project.id }.instructions)
            click("Settings")
            ready()
            click("Pin project")
            ready()
            assertTrue(repository.list().single { it.id == project.id }.pinned)
            click("Settings")
            ready()
            click("Unpin project")
            ready()
            assertTrue(!repository.list().single { it.id == project.id }.pinned)
            click("New chat")
            ready()
            val before = repository.chats().size
            interruptWrite("Create chat")
            failNextRefresh = true
            click("Create chat")
            compose.waitUntil(15_000) { chatCreated.isCompleted }
            recreate()
            releaseChat.complete(Unit)
            compose.waitUntil(15_000) { !vm.state.value.busy && opened.isNotEmpty() }
            recreate()
            compose.waitForIdle()
            assertEquals(1, opened.size)
            assertEquals("Saved. Refresh to see the latest changes.", vm.state.value.error)
            assertEquals(before + 1, repository.chats().size)
            assertTrue(repository.chats().any { "chat/${it.id}" == opened.single() })
            click("Refresh")
            ready()
            click("Memories")
            ready()
            compose.onNodeWithText("New chat").assertDoesNotExist()
            click("Add memory")
            compose.onNodeWithText("Memory").performTextInput("Remember the emulator")
            recreate()
            interruptWrite("Save")
            compose.onNodeWithText("Remember the emulator").assertIsDisplayed()
            click("Save")
            ready()
            assertTrue(repository.memories(project.id).any { it.label == "Remember the emulator" })
            click("Settings")
            ready()
            click("Delete project")
            click("Delete")
            expectDialogError()
            click("Cancel")
            click("Knowledge")
            ready()
            click("Upload reference")
            ready()
            assertTrue(vm.state.value.documents.any { it.label == "device-notes.txt" })

            val reference = vm.state.value.documents.single { it.label == "device-notes.txt" }
            click(reference.label)
            click("Save original")
            compose.waitUntil(15_000) { exports.isNotEmpty() }
            assertEquals(listOf("device-notes.txt" to "Notes for this project"), exports)
            val memory =
                repository.memories(project.id).single { it.label == "Remember the emulator" }
            repository.moveEntry(memory.id, false, null)
            assertTrue(repository.memories(project.id).none { it.id == memory.id })
            repository.deleteEntry(memory.id, false)
            kotlinx.coroutines.withTimeout(30_000) {
                while (repository.documents(project.id).single().status != "ready") {
                    kotlinx.coroutines.delay(250)
                }
            }
            repository.moveEntry(reference.id, true, null)
            repository.deleteEntry(reference.id, true)
            val chatId = repository.createChat(project.id, "openai/gpt-6-luna", "")
            assertEquals(project.id, repository.chats().single { it.id == chatId }.projectId)
            repository.move(chatId, null)
            assertEquals(null, repository.chats().single { it.id == chatId }.projectId)
            kotlinx.coroutines.withTimeout(30_000) {
                while (repository.documents(project.id).isNotEmpty()) kotlinx.coroutines.delay(250)
            }
            val api = connection.projectApi()
            val personal =
                api.chat(
                    kotlinx.serialization.json.buildJsonObject {
                        put("title", kotlinx.serialization.json.JsonPrimitive("Move " + name))
                        put("model", kotlinx.serialization.json.JsonPrimitive("openai/gpt-6-luna"))
                    }
                )
            click("Chats")
            click("Refresh")
            ready()
            click("Move a chat here")
            click(personal.title)
            assertEquals(null, repository.chats().single { it.id == personal.id }.projectId)
            interruptWrite("Move chat")
            click("Move chat")
            ready()
            assertEquals(project.id, repository.chats().single { it.id == personal.id }.projectId)
            repository.delete(project.id)
            assertTrue(repository.list().none { it.id == project.id })
        } finally {
            connection.close()
        }
    }
}

internal fun NativeAcceptanceConnection.projectApi(): ProjectsApi =
    ProjectsApiProviders.projectsApi(retrofit, sessionClient(), sessions)

internal fun NativeAcceptanceConnection.sessionClient() =
    bare.newBuilder()
        .addInterceptor(AccessTokenInterceptor(sessions))
        .authenticator(SessionAuthenticator(sessions))
        .build()
