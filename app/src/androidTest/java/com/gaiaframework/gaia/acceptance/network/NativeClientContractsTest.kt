package com.gaiaframework.gaia

import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.chat.NetworkConversationRepository
import com.gaiaframework.gaia.core.model.WorkUpdates
import com.gaiaframework.gaia.core.network.AccountAccessApi
import com.gaiaframework.gaia.core.network.AccountApi
import com.gaiaframework.gaia.core.network.ActivityApi
import com.gaiaframework.gaia.core.network.AssistantApi
import com.gaiaframework.gaia.core.network.CameraApi
import com.gaiaframework.gaia.core.network.ConnectedDeviceApi
import com.gaiaframework.gaia.core.network.GaiaApi
import com.gaiaframework.gaia.core.network.InsightApi
import com.gaiaframework.gaia.core.network.IntegrationApi
import com.gaiaframework.gaia.core.network.MediaApi
import com.gaiaframework.gaia.core.network.MemoryApi
import com.gaiaframework.gaia.core.network.NotificationApi
import com.gaiaframework.gaia.core.network.RealtimeApi
import com.gaiaframework.gaia.core.network.SpeechApi
import com.gaiaframework.gaia.core.network.TranscriptionApi
import com.gaiaframework.gaia.core.network.VoiceApi
import com.gaiaframework.gaia.core.network.dto.CreateConversationDto
import com.gaiaframework.gaia.core.network.dto.FreshChatDto
import com.gaiaframework.gaia.core.network.dto.WorkUpdatesDto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

/** Opt-in authenticated Retrofit checks on a disposable server. No model calls or external actions. */
class NativeClientContractsTest {
    private fun fixture(block: suspend NativeAcceptanceConnection.() -> Unit) {
        val bridge = InstrumentationRegistry.getArguments().getString("nativeContractsBridge")
        assumeTrue(!bridge.isNullOrBlank())
        runBlocking {
            val connection = NativeAcceptanceConnection.create(requireNotNull(bridge))
            try {
                connection.block()
            } finally {
                connection.close()
            }
        }
    }

    @Test
    fun accountAndIdentityReadCurrentSession() =
        fixture {
            val account = retrofit.create(AccountApi::class.java)
            assertTrue(account.profile().id.isNotBlank())
            account.sessions()
            account.authCapabilities()
            val access = retrofit.create(AccountAccessApi::class.java)
            access.totpStatus()
            access.accountEmailChange()
        }

    @Test
    fun chatPolicyRoundTripsWithoutSendingAMessage() =
        fixture {
            val chats = retrofit.create(GaiaApi::class.java)
            val defaults = retrofit.create(MemoryApi::class.java).chatDefault()
            assertEquals(defaults, chats.chatDefault())
            val model = checkNotNull(InstrumentationRegistry.getArguments().getString("nativeContractsModel"))
            val chat = chats.createConversation(CreateConversationDto("Policy " + UUID.randomUUID(), model, fresh = false))
            try {
                if (defaults.workUpdatesSupported == true) {
                    val policy = WorkUpdates.OnRequest.wire
                    chats.updateWorkUpdates(chat.id, WorkUpdatesDto(policy))
                    assertEquals(policy, chats.conversation(chat.id).workUpdates)
                }
                chats.updateFresh(chat.id, FreshChatDto(true))
                assertEquals(true, chats.conversation(chat.id).fresh)
                val repository = NetworkConversationRepository(chats, retrofit.create(AssistantApi::class.java))
                val before = repository.conversation(chat.id)
                for (instructions in listOf("Use short answers.", "")) {
                    repository.updateInstructions(chat.id, instructions)
                    val saved = repository.conversation(chat.id)
                    assertEquals(instructions.ifEmpty { null }, saved.instructions)
                    assertEquals(before.title, saved.title)
                    assertEquals(before.model, saved.model)
                    assertEquals(before.llmSettings, saved.llmSettings)
                    assertEquals(before.fresh, saved.fresh)
                    assertEquals(before.workUpdates, saved.workUpdates)
                }
                assertTrue(chats.conversations().conversations.any { it.id == chat.id })
            } finally {
                chats.deleteConversation(chat.id)
            }
            assertTrue(chats.conversations().conversations.none { it.id == chat.id })
        }

    @Test
    fun mediaAndAudioCatalogsDecode() =
        fixture {
            val media = retrofit.create(MediaApi::class.java)
            for (type in listOf("image", "video", "audio")) {
                val page = media.mediaPage(type = type, limit = 2)
                assertTrue(page.items.size <= 2 && page.items.all { it.type == type })
            }
            retrofit.create(RealtimeApi::class.java).realtimeProviders()
            retrofit.create(VoiceApi::class.java).models()
            retrofit.create(TranscriptionApi::class.java).capabilities()
            retrofit.create(SpeechApi::class.java).models()
        }

    @Test
    fun devicesAndIntegrationsDecodeWithoutExecutingCommands() =
        fixture {
            val devices = retrofit.create(ConnectedDeviceApi::class.java)
            devices.devices()
            devices.eventRules(null, null, null, 1, 0)
            retrofit.create(CameraApi::class.java).capabilities()
            retrofit.create(GaiaApi::class.java).computers(null, null)
            retrofit.create(IntegrationApi::class.java).integrations()
        }

    @Test
    fun activityAndNotificationReadsKeepTheSameOwner() =
        fixture {
            val account = retrofit.create(AccountApi::class.java)
            val owner = account.profile().id
            val activity = retrofit.create(ActivityApi::class.java)
            activity.summary()
            activity.capabilities()
            val insights = retrofit.create(InsightApi::class.java)
            insights.status()
            insights.preferences()
            val notifications = retrofit.create(NotificationApi::class.java)
            notifications.notifications(false)
            notifications.notificationPreferences()
            assertTrue(owner == account.profile().id)
        }
}
