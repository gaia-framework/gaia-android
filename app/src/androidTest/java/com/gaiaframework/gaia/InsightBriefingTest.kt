package com.gaiaframework.gaia

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.insights.NetworkInsightRepository
import com.gaiaframework.gaia.core.designsystem.GaiaTheme
import com.gaiaframework.gaia.core.model.VoiceCaption
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.model.insights.InsightVoiceOffer
import com.gaiaframework.gaia.core.network.InsightApi
import com.gaiaframework.gaia.insights.BriefingBanner
import com.gaiaframework.gaia.insights.BriefingConsent
import com.gaiaframework.gaia.insights.VoiceBriefing
import com.gaiaframework.gaia.insights.idleCall
import com.gaiaframework.gaia.insights.withLocalSpeech
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.net.InetAddress

class InsightBriefingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val consent = BriefingConsent()
    private val id = "46204523-2fb7-435d-b610-5e2c14f5239d"
    private val states =
        MutableStateFlow(
            VoiceSessionState(
                live = true,
                connection = VoiceConnectionState.ACTIVE,
                sessionId = "session",
                conversationId = "conversation",
                captions = listOf(VoiceCaption("a", "m", "assistant", "Ready", 1, 1, 1)),
            ),
        )

    @Test fun serverRequiresConsentBeforePrivateSpeech() {
        answerOffer { compose.onNodeWithText("Read aloud").performClick() }
    }

    @Test fun aSpokenAnswerWaitsForTheTurnBoundary() =
        answerOffer {
            val initial = states.value
            val caller = VoiceCaption("b", "m2", "user", "Read my briefing.", 1, 2, 1)
            val boundary = VoiceCaption("c", "m3", "assistant", "Okay", 1, 3, 1)
            states.value = initial.copy(inputLevel = 0.7f)
            compose.waitUntil(5_000) { consent.visible.value == null }
            states.value = initial.copy(captions = initial.captions + caller)
            compose.waitForIdle()
            states.value = initial.copy(captions = initial.captions + caller + boundary)
        }

    @Test fun lateCallerCaptionCompletesAfterTheReply() =
        answerOffer {
            val initial = states.value
            val partial = VoiceCaption("b", "m2", "user", "Read my", 1, 2, 1)
            val boundary = VoiceCaption("c", "m3", "assistant", "Okay.", 1, 3, 1)
            states.value = initial.copy(inputLevel = 0.7f)
            compose.waitUntil(5_000) { consent.visible.value == null }
            states.value = initial.copy(captions = initial.captions + partial)
            compose.waitForIdle()
            states.value = initial.copy(captions = initial.captions + partial + boundary)
            runBlocking { delay(900) }
            val complete = partial.copy(text = "Read my briefing.", revision = 2)
            states.value = initial.copy(captions = initial.captions + complete + boundary)
        }

    private fun answerOffer(answer: () -> Unit) {
        val deviceSpeech = InstrumentationRegistry.getArguments().getString("gaiaLocalSpeech") == "true"
        val spoken = mutableListOf<String>()
        compose.setContent { GaiaTheme { BriefingBanner(consent.visible) } }
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val repo = repository(server)
            val offer = """{"announcement":"${InsightVoiceOffer.BRIEFING}","offerId":"$id","count":2}"""
            server.enqueue(MockResponse().setBody(offer))
            server.enqueue(MockResponse().setBody("""{"announcement":null,"briefing":"Two updates are ready."}"""))
            runBlocking {
                val task =
                    launch(Dispatchers.Main) {
                        val call = requireNotNull(states.value.idleCall())
                        if (deviceSpeech) {
                            withLocalSpeech(compose.activity) { play ->
                                VoiceBriefing(repo, states, consent) { play(it) && spoken.add(it) }.run(call, true)
                            }
                        } else {
                            VoiceBriefing(repo, states, consent) { spoken.add(it) }.run(call, true)
                        }
                    }
                compose.waitUntil(25_000) { consent.visible.value != null || task.isCompleted }
                assertEquals(listOf(InsightVoiceOffer.BRIEFING), spoken)
                assertEquals(1, server.requestCount)
                answer()
                withTimeout(25_000) { task.join() }
            }
            assertEquals(listOf(InsightVoiceOffer.BRIEFING, "Two updates are ready."), spoken)
            assertTrue(JSONObject(server.takeRequest().body.readUtf8()).getBoolean("briefing"))
            val reply = JSONObject(server.takeRequest().body.readUtf8())
            assertEquals(id, reply.getString("offerId"))
            assertEquals("accept", reply.getString("answer"))
            assertTrue(!reply.has("briefing"))
        }
    }

    @Test fun legacyServerRejectsTheNewFieldBeforeTheGenericOffer() {
        MockWebServer().use { server ->
            server.start(InetAddress.getByName("127.0.0.1"), 0)
            val repo = repository(server)
            server.enqueue(MockResponse().setResponseCode(400))
            server.enqueue(MockResponse().setBody("""{"announcement":"${InsightVoiceOffer.GENERIC}"}"""))
            val response = runBlocking { repo.offer("conversation", "session", true) }
            assertEquals(InsightVoiceOffer.Generic, response)
            assertTrue(JSONObject(server.takeRequest().body.readUtf8()).getBoolean("briefing"))
            assertTrue(!JSONObject(server.takeRequest().body.readUtf8()).has("briefing"))
        }
    }

    private fun repository(server: MockWebServer): NetworkInsightRepository {
        val retrofit =
            Retrofit
                .Builder()
                .baseUrl("http://127.0.0.1:${server.port}/api/v1/")
                .addConverterFactory(Json.asConverterFactory("application/json".toMediaType()))
                .build()
        return NetworkInsightRepository(retrofit.create(InsightApi::class.java))
    }
}
