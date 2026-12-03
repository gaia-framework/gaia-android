package com.gaiaframework.gaia

import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.data.features.NetworkApiKeyRepository
import com.gaiaframework.gaia.core.data.features.NetworkAssistantRepository
import com.gaiaframework.gaia.core.data.features.NetworkCameraRepository
import com.gaiaframework.gaia.core.data.features.NetworkConnectedDeviceRepository
import com.gaiaframework.gaia.core.data.features.NetworkPromptRepository
import com.gaiaframework.gaia.core.model.DeviceRuleDraft
import com.gaiaframework.gaia.core.model.DeviceRuleEffect
import com.gaiaframework.gaia.core.model.NewAssistant
import com.gaiaframework.gaia.core.model.NewConversation
import com.gaiaframework.gaia.core.network.AccountApi
import com.gaiaframework.gaia.core.network.ApiKeysApi
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.CameraApi
import com.gaiaframework.gaia.core.network.ConnectedDeviceApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.ImageCatalogApi
import com.gaiaframework.gaia.core.network.MediaApi
import com.gaiaframework.gaia.core.network.PromptApi
import com.gaiaframework.gaia.core.network.di.AuthenticatedApiProviders
import com.gaiaframework.gaia.core.network.dto.CreateRunDto
import com.gaiaframework.gaia.core.network.dto.RunContentDto
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

/** Opt-in, signed-in development API checks. Only request-owned records are mutated or deleted. */
class FeatureParityLiveAcceptanceTest {
    @Before fun optIn() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("gaiaFeatureParityLive") == "true")
    }

    @Test fun catalogRoundTripsPreserveExistingRecords() =
        runBlocking {
            SignedInDevelopmentFixture().use { fixture ->
                fixture.awaitSignIn()
                val prompts = NetworkPromptRepository(fixture.retrofit.create(PromptApi::class.java))
                val assistants = NetworkAssistantRepository(fixture.retrofit.create(AssistantApi::class.java))
                val originalPrompts = prompts.prompts().map { it.id }.toSet()
                val originalAssistants = assistants.assistants().map { it.id }.toSet()
                val marker = "Android parity ${UUID.randomUUID()}"
                val model =
                    fixture.retrofit
                        .create(ImageCatalogApi::class.java)
                        .models("llm")
                        .models
                        .first()
                        .id
                try {
                    val prompt = prompts.save(null, marker, "Disposable acceptance", "Review {{topic}}")
                    assertEquals("Review {{topic}}", prompts.prompts().single { it.id == prompt.id }.template)
                    prompts.save(prompt.id, marker, "Updated acceptance", "Summarize {{topic}}")
                    assertEquals("Summarize {{topic}}", prompts.prompts().single { it.id == prompt.id }.template)
                    val assistant =
                        assistants.create(
                            NewAssistant(marker, "Disposable acceptance", model, "Reply briefly.", emptyList()),
                        )
                    assertEquals("Reply briefly.", assistants.assistant(assistant.id).instructions)
                    assertTrue(assistants.updateDelegation(assistant.id, true).delegationEnabled)
                    assertTrue(assistants.assistant(assistant.id).delegationEnabled)
                } finally {
                    prompts.prompts().filter { it.name == marker && it.id !in originalPrompts }.forEach { prompts.delete(it.id) }
                    val ownedAssistants = assistants.assistants().filter { it.name == marker && it.id !in originalAssistants }
                    ownedAssistants.forEach { assistants.delete(it.id) }
                }
                assertTrue(prompts.prompts().map { it.id }.containsAll(originalPrompts))
                assertTrue(assistants.assistants().map { it.id }.containsAll(originalAssistants))
                assertTrue(prompts.prompts().none { it.name == marker })
                assertTrue(assistants.assistants().none { it.name == marker })
            }
        }

    @Test fun libraryQueriesAndPagingDecodeWithoutChangingMedia() =
        runBlocking {
            SignedInDevelopmentFixture().use { fixture ->
                fixture.awaitSignIn()
                val api = fixture.retrofit.create(MediaApi::class.java)
                for (sort in listOf("newest", "oldest")) {
                    val page = api.mediaPage(limit = 1, sort = sort)
                    assertTrue(page.items.size <= 1)
                    page.nextCursor?.let { cursor ->
                        val next = api.mediaPage(cursor = cursor, limit = 1, sort = sort)
                        assertTrue(next.items.none { item -> page.items.any { it.id == item.id } })
                    }
                }
                for (type in listOf("image", "video", "audio", "document")) {
                    assertTrue(api.mediaPage(type = type).items.all { it.type == type })
                }
                assertTrue(api.mediaPage(query = "Android-no-match-${UUID.randomUUID()}").items.isEmpty())
            }
        }

    @Test fun profileNamePersistsAndIsRestoredWithoutRevokingSessions(): Unit =
        runBlocking {
            SignedInDevelopmentFixture().use { fixture ->
                fixture.awaitSignIn()
                val api = fixture.retrofit.create(AccountApi::class.java)
                val original = api.profile()
                val name = requireNotNull(original.name) { "This opt-in check needs a restorable display name." }
                val marker = "Android parity ${UUID.randomUUID()}"
                api.sessions()
                try {
                    api.updateProfileName(mapOf("name" to marker))
                    val updated = api.profile()
                    assertTrue(updated.id == original.id && updated.name == marker)
                } finally {
                    val current = api.profile()
                    if (current.id == original.id && current.name == marker) api.updateProfileName(mapOf("name" to name))
                }
                assertTrue(api.profile().name == name)
                api.sessions()
            }
        }

    @Test fun renameAndReasoningProduceCompletedRuns() =
        runBlocking {
            SignedInDevelopmentFixture().use { fixture ->
                fixture.awaitSignIn()
                val api = fixture.retrofit.create(GaiaApi::class.java)
                val conversations = NetworkConversationRepository(api, fixture.retrofit.create(AssistantApi::class.java))
                val models =
                    fixture.retrofit
                        .create(ImageCatalogApi::class.java)
                        .models("llm")
                        .models
                val model =
                    models
                        .filter { it.supportedReasoningEfforts.isNotEmpty() }
                        .sortedBy { if (it.id.contains("luna") || it.id.contains("mini")) 0 else 1 }
                        .first()
                val title = "Android parity ${UUID.randomUUID()}"
                val conversation =
                    conversations.create(
                        NewConversation(title, model.id, "Do not call tools. Follow the requested short response."),
                    )
                try {
                    conversations.rename(conversation.id, "$title renamed")
                    val renamed = conversations.conversation(conversation.id)
                    assertEquals("$title renamed", renamed.title)
                    assertEquals(conversation.model, renamed.model)
                    assertEquals(conversation.instructions, renamed.instructions)
                    val effort = model.supportedReasoningEfforts.firstOrNull { it == "low" } ?: model.supportedReasoningEfforts.first()
                    val selections = listOf(JsonObject(mapOf("reasoningEffort" to JsonPrimitive(effort))), JsonObject(emptyMap()))
                    for (settings in selections) {
                        val run =
                            api.createRun(
                                CreateRunDto(
                                    conversation.id,
                                    listOf(RunContentDto("text", "Reply exactly: Android parity verified.")),
                                    model = model.id,
                                    settings = settings,
                                ),
                            )
                        val terminal =
                            withTimeout(120_000) {
                                var current = api.run(run.runId)
                                while (current.status in setOf("queued", "running")) {
                                    delay(500)
                                    current = api.run(run.runId)
                                }
                                current
                            }
                        assertEquals("completed", terminal.status)
                    }
                    assertTrue(
                        conversations.messages(conversation.id).any { message ->
                            message.content.any {
                                it.text?.contains("Android parity verified") ==
                                    true
                            }
                        },
                    )
                } finally {
                    conversations.delete(conversation.id)
                }
            }
        }

    @Test fun disabledOrderedRuleRoundTripsAndIsRemoved() =
        runBlocking {
            SignedInDevelopmentFixture().use { fixture ->
                fixture.awaitSignIn()
                val api = AuthenticatedApiProviders.connectedDeviceApi(fixture.retrofit, fixture.json, fixture.client)
                val repository = NetworkConnectedDeviceRepository(api)
                val effects =
                    listOf(
                        DeviceRuleEffect(
                            id = "first",
                            type = "notify",
                            delivery = "notification_only",
                            title = "Parity",
                            message = "First",
                        ),
                        DeviceRuleEffect(
                            id = "second",
                            type = "post_message",
                            delivery = "dedicated_conversation",
                            message = "Second",
                            notify = false,
                        ),
                    )
                val draft =
                    DeviceRuleDraft("Android parity ${UUID.randomUUID()}", false, null, "parity.validation", null, 60, 60, 1, effects)
                val created = repository.saveEventRule(null, draft)
                try {
                    assertFalse(created.enabled)
                    assertEquals(listOf("first", "second"), created.effects.map { it.id })
                    val updated = repository.saveEventRule(created.id, draft.copy(effects = effects.reversed()))
                    assertEquals(listOf("second", "first"), updated.effects.map { it.id })
                    assertFalse(updated.enabled)
                } finally {
                    repository.deleteEventRule(created.id)
                }
            }
        }

    @Test fun personalKeyCreationAndRevocationLeaveExistingKeysIntact() =
        runBlocking {
            SignedInDevelopmentFixture().use { fixture ->
                fixture.awaitSignIn()
                val repository = NetworkApiKeyRepository(fixture.retrofit.create(ApiKeysApi::class.java))
                val before = repository.keys().map { it.id }.toSet()
                val name = "Android parity ${UUID.randomUUID()}"
                try {
                    val secret = repository.create(name)
                    assertTrue("The one-time secret must be nonempty.", secret.reveal().isNotBlank())
                    assertEquals("ApiKeySecret(<redacted>)", secret.toString())
                    assertEquals(1, repository.keys().count { it.name == name })
                } finally {
                    repository.keys().filter { it.name == name && it.id !in before }.forEach { repository.revoke(it.id) }
                }
                val after = repository.keys()
                assertTrue(after.none { it.name == name })
                assertTrue(after.map { it.id }.containsAll(before))
            }
        }

    @Test fun cameraDiscoveryDecodesDevelopmentCapabilitiesAndOwnedHistory() =
        runBlocking {
            SignedInDevelopmentFixture().use { fixture ->
                fixture.awaitSignIn()
                val repository = NetworkCameraRepository(fixture.retrofit.create(CameraApi::class.java))
                repository.capabilities()
                repository.sessions()
                val devices = NetworkConnectedDeviceRepository(fixture.retrofit.create(ConnectedDeviceApi::class.java)).devices()
                assertTrue(
                    devices.all { device ->
                        device.realtimeMediaSources.all { source -> source.profiles.all { it.id.isNotBlank() } }
                    },
                )
            }
        }
}
