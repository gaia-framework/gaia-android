package com.gaiaframework.gaia

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkDeskRepository
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionMode
import com.gaiaframework.gaia.core.model.desk.canApprove
import com.gaiaframework.gaia.core.network.di.DeskNetworkModule
import com.gaiaframework.gaia.feature.voice.VoiceAction
import com.gaiaframework.gaia.feature.voice.VoiceScreen
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.time.Instant
import java.util.UUID

/** Only a reversed disposable test server, selected Live provider and synthetic speech. No mailbox connection. */
class NativeVoiceDeskTest {
    @Test
    fun prepareByVoiceThenReviewFromDesk() {
        val args = InstrumentationRegistry.getArguments()
        val bridge = args.getString("nativeVoiceDeskBridge")
        assumeTrue("Explicit disposable Desk fixture required", bridge != null)
        check(args.getString("nativeVoiceInterruption") == "true")
        check(args.getString("nativeVoiceModelId") != null)
        val instrument = InstrumentationRegistry.getInstrumentation()
        grantAcceptanceMicrophone()
        val fixture =
            runBlocking {
                NativeVoiceLiveFixture.create(instrument.targetContext, checkNotNull(bridge), listOf("prepare_desk_item"))
            }
        val store = ViewModelStore()
        val activity = ActivityScenario.launch(ComponentActivity::class.java)
        try {
            val scenario = VoiceDeskScenario(fixture, checkNotNull(bridge))
            val model = fixture.viewModel
            instrument.runOnMainSync { store.put("desk", model) }
            activity.onActivity { it.setContent { MaterialTheme { VoiceScreen(viewModel = model) } } }
            awaitDesk("voice catalog") { !model.state.value.loading }
            val live =
                model.state.value.models
                    .acceptanceLiveModel()
            check(live.appTransports?.preferred == "websocket")
            instrument.runOnMainSync {
                model.selectAcceptanceLive(live)
                model.onAction(VoiceAction.ConversationChanged(scenario.conversation))
                model.onAction(VoiceAction.Start(VoiceSessionMode.Call))
            }
            awaitDesk("voice connection") { model.sessionState.value.connection == VoiceConnectionState.ACTIVE }
            scenario.verify(requireNotNull(model.sessionState.value.sessionId))
        } finally {
            activity.close()
            instrument.runOnMainSync { store.clear() }
            runBlocking { fixture.close() }
        }
    }
}

private class VoiceDeskScenario(
    private val fixture: NativeVoiceLiveFixture,
    private val bridge: String,
) {
    private val desk = NetworkDeskRepository(DeskNetworkModule.desk(fixture.connection.configuration, fixture.connection.client))
    private val first = get("pcm")
    private val second = get("continue")
    private val previous =
        runBlocking {
            desk
                .home()
                .items
                .map { it.id }
                .toSet()
        }
    val conversation = UUID.fromString(get("conversation").decodeToString().trim()).toString()

    private fun get(path: String): ByteArray =
        fixture.connection.bare.newCall(Request.Builder().url("$bridge/$path").build()).execute().use {
            check(it.isSuccessful)
            it.body.bytes()
        }

    fun verify(sessionId: String) {
        val speaker = requireNotNull(fixture.spokenInterruption)

        fun read() = runBlocking { fixture.voices.session(sessionId) }.also { check(it.conversationId == conversation) }

        fun prepared() =
            runBlocking {
                desk.home().items.filter { it.id !in previous && it.input.title.contains("Cobalt", ignoreCase = true) }
            }
        speaker.startSocketTurn(first)
        awaitDesk("synthetic request and pending document") {
            quiet() && read().tasks.isNotEmpty() && prepared().isNotEmpty()
        }
        val item = prepared().single()
        check(item.canApprove(Instant.now()) && item.input.kind == "document" && item.input.provider == "local")
        check(item.input.body?.contains("orchid", ignoreCase = true) == true)
        speaker.startSocketTurn(second)
        awaitDesk("spoken continuation without approval") {
            quiet() && read().captions.count { it.speaker == "user" } >= 2
        }
        fixture.runtime.stop()
        awaitDesk("closed session") { read().status == "closed" }
        check(fixture.audio.nonzeroCaptureBytes.get() == 0L)
        check(fixture.audio.outputBytes.get() > 0L)
        check(prepared().single() == item)
        runBlocking {
            check(desk.item(item.id) == item)
            check(desk.decide(item, approve = false).status == "cancelled")
            fixture.report(bridge, JSONObject().put("outputBytes", fixture.audio.outputBytes.get()).put("tasks", read().tasks.size))
        }
    }

    private fun quiet(): Boolean {
        val speaker = requireNotNull(fixture.spokenInterruption)
        val at = speaker.injectedAtMs
        return at > 0 &&
            speaker.lastSpeechOutputAtMs > at &&
            SystemClock.elapsedRealtime() - speaker.lastSpeechOutputAtMs >= 2500 &&
            SystemClock.elapsedRealtime() - at >= 5000
    }
}

private fun awaitDesk(
    step: String,
    ready: () -> Boolean,
) {
    val deadline = SystemClock.elapsedRealtime() + 90_000
    while (!ready()) {
        check(SystemClock.elapsedRealtime() < deadline) { "Timed out during $step" }
        SystemClock.sleep(650)
    }
}
