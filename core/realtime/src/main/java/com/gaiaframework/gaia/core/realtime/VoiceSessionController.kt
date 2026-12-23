package com.gaiaframework.gaia.core.realtime

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.domain.voice.VoiceNavigation
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.VoiceInputImage
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

typealias VoiceSessionMode = com.gaiaframework.gaia.core.model.VoiceSessionMode
typealias VoiceSessionConfiguration = com.gaiaframework.gaia.core.model.VoiceSessionConfiguration

@Singleton
class VoiceSessionController
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val engine: VoiceRuntime,
    ) : VoiceSessions {
        override val navigation = VoiceNavigation()
        override val state = engine.state
        override val clipUpdates get() = engine.clipUpdates

        override fun start(configuration: VoiceSessionConfiguration) {
            val intent =
                Intent(context, MicrophoneSessionService::class.java)
                    .putExtra(EXTRA_PROVIDER, configuration.provider)
                    .putExtra(EXTRA_MODE, configuration.mode.wireName)
                    .putExtra(EXTRA_CONVERSATION_ID, configuration.conversationId)
                    .putExtra(EXTRA_MODEL, configuration.model)
                    .putExtra(EXTRA_VOICE, configuration.voice)
                    .putExtra(EXTRA_INSTRUCTIONS, configuration.instructions)
                    .putExtra(EXTRA_VOICE_INSTRUCTIONS, configuration.voiceInstructions)
                    .putStringArrayListExtra(EXTRA_TOOL_NAMES, configuration.toolNames?.let(::ArrayList))
                    .putExtra(EXTRA_TARGET_LANGUAGE, configuration.targetLanguage)
                    .putExtra(EXTRA_NOISE_REDUCTION, configuration.noiseReductionEnabled)
                    .putExtra(EXTRA_PLAY_TRANSLATED_AUDIO, configuration.playTranslatedAudio)
                    .putExtra(EXTRA_SUPPORTS_SUBAGENTS, configuration.supportsSubagents)
                    .putExtra(EXTRA_SUPPORTS_TEAMS, configuration.supportsAgentTeams)
                    .putExtra(EXTRA_TEAM_PRESET, configuration.teamPresetId)
                    .putExtra(EXTRA_RUNTIME, configuration.runtime)
                    .putExtra(EXTRA_CATALOG_MODEL_ID, configuration.catalogModelId)
            ContextCompat.startForegroundService(context, intent)
        }

        override fun setMuted(muted: Boolean) {
            engine.muted = muted
        }

        override fun setOutputMuted(muted: Boolean) {
            engine.setOutputMuted(muted)
        }

        override fun setRecording(enabled: Boolean) {
            engine.setRecording(enabled)
        }

        override fun decideTracking(
            requestId: String,
            approve: Boolean,
        ) {
            engine.decideTracking(requestId, approve)
        }

        override suspend fun sendText(text: String) {
            engine.sendText(text)
        }

        override suspend fun sendInput(
            text: String,
            images: List<VoiceInputImage>,
            mediaIds: List<String>,
        ) {
            engine.sendText(text, images, mediaIds)
        }

        override fun offerVideo(frame: VoiceControlAction.VideoFrame) = engine.offerVideo(frame)

        override fun stop() {
            context.stopService(Intent(context, MicrophoneSessionService::class.java))
            engine.stop()
        }

        override suspend fun exportTranslationAudio(): MediaExport = engine.exportTranslationAudio()

        companion object {
            const val EXTRA_PROVIDER = "provider"
            const val EXTRA_MODE = "mode"
            const val EXTRA_CONVERSATION_ID = "conversationId"
            const val EXTRA_MODEL = "model"
            const val EXTRA_VOICE = "voice"
            const val EXTRA_INSTRUCTIONS = "instructions"
            const val EXTRA_VOICE_INSTRUCTIONS = "voiceInstructions"
            const val EXTRA_TOOL_NAMES = "toolNames"
            const val EXTRA_TARGET_LANGUAGE = "targetLanguage"
            const val EXTRA_NOISE_REDUCTION = "noiseReduction"
            const val EXTRA_PLAY_TRANSLATED_AUDIO = "playTranslatedAudio"
            const val EXTRA_TEAM_PRESET = "teamPreset"
            const val EXTRA_SUPPORTS_TEAMS = "supportsAgentTeams"
            const val EXTRA_SUPPORTS_SUBAGENTS = "supportsSubagents"
            const val EXTRA_RUNTIME = "runtime"
            const val EXTRA_CATALOG_MODEL_ID = "catalogModelId"
        }
    }
