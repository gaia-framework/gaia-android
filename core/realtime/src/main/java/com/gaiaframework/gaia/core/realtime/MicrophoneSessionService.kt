package com.gaiaframework.gaia.core.realtime

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.model.UserEvent
import com.gaiaframework.gaia.core.model.deletedConversationId
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MicrophoneSessionService : Service() {
    @Inject lateinit var engine: VoiceRuntime

    @Inject lateinit var userEvents: UserEventRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var started = false

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "GAIA voice", NotificationManager.IMPORTANCE_LOW))
        val stopIntent =
            PendingIntent.getService(
                this,
                0,
                Intent(this, MicrophoneSessionService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        startForeground(
            NOTIFICATION_ID,
            NotificationCompat
                .Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("GAIA voice is active")
                .setContentText("Using the microphone for your realtime session")
                .setOngoing(true)
                .addAction(0, "End", stopIntent)
                .build(),
        )
        // The chat screen may be gone while a minimized call is still capturing audio.
        scope.launch {
            userEvents.events.collect { event ->
                if (event.deletesVoiceOwner(engine.state.value)) {
                    engine.stop()
                    stopSelf()
                }
            }
        }
        scope.launch {
            engine.state.collect { state ->
                if (state.connection !in setOf(VoiceConnectionState.IDLE, VoiceConnectionState.FAILED)) {
                    started = true
                } else if (started) {
                    stopSelf()
                }
            }
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent == null || intent.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val configuration = intent.toVoiceConfiguration()
        scope.launch { engine.start(configuration) }

        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (engine.state.value.connection !in setOf(VoiceConnectionState.IDLE, VoiceConnectionState.FAILED)) engine.stop()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        const val CHANNEL = "gaia_voice"
        const val NOTIFICATION_ID = 7401
        const val ACTION_STOP = "com.gaiaframework.gaia.STOP_VOICE"
    }
}

internal fun UserEvent.deletesVoiceOwner(state: VoiceSessionState): Boolean {
    if (state.connection == VoiceConnectionState.IDLE || state.connection == VoiceConnectionState.FAILED) return false
    val id = deletedConversationId ?: return false
    return id == state.conversationId
}

private fun Intent.toVoiceConfiguration(): VoiceSessionConfiguration {
    val mode =
        when (getStringExtra(VoiceSessionController.EXTRA_MODE)) {
            VoiceSessionMode.Inline.wireName -> VoiceSessionMode.Inline
            VoiceSessionMode.Translation.wireName -> VoiceSessionMode.Translation
            else -> VoiceSessionMode.Call
        }
    return VoiceSessionConfiguration(
        provider = getStringExtra(VoiceSessionController.EXTRA_PROVIDER) ?: "openai",
        mode = mode,
        conversationId = getStringExtra(VoiceSessionController.EXTRA_CONVERSATION_ID),
        model = getStringExtra(VoiceSessionController.EXTRA_MODEL),
        voice = getStringExtra(VoiceSessionController.EXTRA_VOICE),
        instructions = getStringExtra(VoiceSessionController.EXTRA_INSTRUCTIONS),
        voiceInstructions = getStringExtra(VoiceSessionController.EXTRA_VOICE_INSTRUCTIONS),
        toolNames = getStringArrayListExtra(VoiceSessionController.EXTRA_TOOL_NAMES)?.toList(),
        targetLanguage = getStringExtra(VoiceSessionController.EXTRA_TARGET_LANGUAGE) ?: "es",
        noiseReductionEnabled = getBooleanExtra(VoiceSessionController.EXTRA_NOISE_REDUCTION, true),
        playTranslatedAudio = getBooleanExtra(VoiceSessionController.EXTRA_PLAY_TRANSLATED_AUDIO, true),
        supportsAgentTeams = getBooleanExtra(VoiceSessionController.EXTRA_SUPPORTS_TEAMS, false),
        teamPresetId = getStringExtra(VoiceSessionController.EXTRA_TEAM_PRESET),
        supportsSubagents = getBooleanExtra(VoiceSessionController.EXTRA_SUPPORTS_SUBAGENTS, false),
        runtime = getStringExtra(VoiceSessionController.EXTRA_RUNTIME) ?: "realtime",
        catalogModelId = getStringExtra(VoiceSessionController.EXTRA_CATALOG_MODEL_ID),
    )
}
