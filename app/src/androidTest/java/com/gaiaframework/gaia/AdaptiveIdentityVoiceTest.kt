package com.gaiaframework.gaia

import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkIdentityRepository
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.IdentityFilter
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionConfiguration
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.network.IdentityApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Streams a synthetic caller through Android's production managed voice runtime into a disposable conversation. */
class AdaptiveIdentityVoiceTest {
    @Test fun projectCall() {
        val arguments = InstrumentationRegistry.getArguments()
        val bridge = arguments.getString("nativeVoiceBridge")
        val conversation = arguments.getString("gaiaIdentityVoiceChat")
        assumeTrue("Requires an isolated backend and a synthetic caller", bridge != null && conversation != null)
        grantAcceptanceMicrophone()
        runBlocking {
            val fixture = NativeVoiceLiveFixture.create(InstrumentationRegistry.getInstrumentation().targetContext, checkNotNull(bridge))
            try {
                val voice = fixture.voices.models().first { it.isLive && it.provider == "openai" }
                val existing =
                    fixture.conversations
                        .messages(checkNotNull(conversation))
                        .map { it.id }
                        .toSet()
                fixture.audio.beginLogicalCall()
                fixture.runtime.start(
                    VoiceSessionConfiguration(
                        provider = voice.provider,
                        mode = VoiceSessionMode.Inline,
                        conversationId = checkNotNull(conversation),
                        model = voice.providerModel,
                        voice = "marin",
                        catalogModelId = voice.id,
                        runtime = "live",
                        toolNames = emptyList(),
                        voiceInstructions = "Listen to the caller and acknowledge briefly.",
                    ),
                )
                withTimeout(40_000) {
                    while (fixture.runtime.state.value.connection != VoiceConnectionState.ACTIVE) {
                        check(
                            fixture.runtime.state.value.connection != VoiceConnectionState.FAILED,
                        ) { fixture.diagnostics.takeLast(4).toString() }
                        delay(100)
                    }
                }
                assertEquals(conversation, fixture.runtime.state.value.conversationId)
                withTimeout(45_000) {
                    while (fixture.runtime.state.value.durationSeconds < 20) {
                        check(
                            fixture.runtime.state.value.connection == VoiceConnectionState.ACTIVE,
                        ) { fixture.diagnostics.takeLast(4).toString() }
                        delay(200)
                    }
                }
                assertTrue(fixture.runtime.state.value.sessionId != null)
                fixture.runtime.stop()
                verifyJournal(fixture, conversation, existing)
            } finally {
                fixture.close()
            }
        }
    }

    @Test fun realtimeGatewayProjectCall() {
        val arguments = InstrumentationRegistry.getArguments()
        val bridge = arguments.getString("nativeVoiceBridge")
        val conversation = arguments.getString("gaiaIdentityGatewayChat")
        assumeTrue("Requires an emulator microphone fixture and isolated backend", bridge != null && conversation != null)
        val id = checkNotNull(conversation)
        grantAcceptanceMicrophone()
        runBlocking {
            val fixture = NativeVoiceLiveFixture.create(InstrumentationRegistry.getInstrumentation().targetContext, checkNotNull(bridge))
            try {
                val existing =
                    fixture.conversations
                        .messages(id)
                        .map { it.id }
                        .toSet()
                val voice = fixture.voices.models().first { it.runtime == "realtime" && it.provider == "openai" }
                fixture.runtime.start(
                    VoiceSessionConfiguration(
                        provider = voice.provider,
                        mode = VoiceSessionMode.Inline,
                        conversationId = id,
                        model = voice.providerModel,
                        voice = "marin",
                        catalogModelId = voice.id,
                        runtime = voice.runtime,
                        toolNames = emptyList(),
                    ),
                )
                withTimeout(40_000) {
                    while (fixture.runtime.state.value.connection != VoiceConnectionState.ACTIVE) {
                        check(fixture.runtime.state.value.connection != VoiceConnectionState.FAILED) { "Realtime connection failed" }
                        delay(100)
                    }
                }
                android.util.Log.i("GaiaIdentityGateway", "Fixture microphone ready for " + id)
                val expectedPhrase = arguments.getString("gaiaIdentitySpeechMarker")
                withTimeout(45_000) {
                    while (fixture.conversations.messages(id).none { it.matchesSpeech(existing, expectedPhrase) }) delay(500)
                }
                fixture.runtime.stop()
                verifyJournal(fixture, id, existing)
            } finally {
                fixture.close()
            }
        }
    }

    private fun ConversationMessage.matchesSpeech(
        existing: Set<String>,
        phrase: String?,
    ): Boolean {
        if (role != "user" || id in existing) return false
        return phrase == null || content.any { it.text?.contains(phrase, ignoreCase = true) == true }
    }

    private suspend fun verifyJournal(
        fixture: NativeVoiceLiveFixture,
        id: String,
        existing: Set<String>,
    ) {
        val conversation = fixture.conversations.conversation(id)
        val ownerTurns =
            withTimeout(30_000) {
                var turns = emptySet<String>()
                while (turns.isEmpty()) {
                    turns =
                        fixture.conversations
                            .messages(id)
                            .filter { it.role == "user" && it.id !in existing }
                            .map { it.id }
                            .toSet()
                    if (turns.isEmpty()) delay(500)
                }
                turns
            }
        val journal = NetworkIdentityRepository(fixture.connection.retrofit.create(IdentityApi::class.java))

        suspend fun records() =
            journal.journal(conversation.assistantId, IdentityFilter(), null).entries.filter {
                it.messageId in
                    ownerTurns
            }
        if (conversation.fresh == true) {
            delay(4_000)
            assertTrue(records().isEmpty())
        } else {
            withTimeout(60_000) {
                while (records().none { it.evidence.isNotBlank() }) delay(750)
            }
        }
    }
}
