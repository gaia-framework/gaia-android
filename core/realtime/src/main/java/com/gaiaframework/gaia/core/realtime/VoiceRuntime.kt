package com.gaiaframework.gaia.core.realtime

import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.model.VoiceInputImage
import com.gaiaframework.gaia.core.realtime.live.GaiaLiveVoiceEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** Selects explicit GAIA runtimes above the unchanged legacy provider/translation adapter. */
@Singleton
class VoiceRuntime
    @Inject
    constructor(
        private val realtime: RealtimeVoiceEngine,
        private val live: GaiaLiveVoiceEngine,
    ) {
        // Forward UI state on Main; transport and device processing keep their own dispatchers.
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        private val mutableState = MutableStateFlow(VoiceSessionState())
        val state = mutableState.asStateFlow()
        val clipUpdates get() = live.clipUpdates

        @Volatile private var usingLive = false

        init {
            scope.launch { realtime.state.collect { if (!usingLive) mutableState.value = it } }
            scope.launch { live.state.collect { if (usingLive) mutableState.value = it } }
        }

        suspend fun start(configuration: VoiceSessionConfiguration) {
            realtime.stop()
            live.end()
            usingLive = configuration.runtime == "live" && configuration.mode != VoiceSessionMode.Translation
            if (usingLive) live.start(configuration) else realtime.start(configuration)
        }

        var muted: Boolean
            get() = state.value.muted
            set(value) {
                if (usingLive) live.setMuted(value) else realtime.muted = value
            }

        fun setOutputMuted(value: Boolean) {
            if (usingLive) live.setOutputMuted(value)
        }

        fun setRecording(value: Boolean) {
            if (usingLive) live.setRecording(value)
        }

        fun decideTracking(
            requestId: String,
            approve: Boolean,
        ) {
            if (!usingLive) realtime.tracking.decide(requestId, approve)
        }

        suspend fun sendText(
            value: String,
            images: List<VoiceInputImage> = emptyList(),
            mediaIds: List<String> = emptyList(),
        ) {
            check(usingLive)
            live.sendText(value, images, mediaIds)
        }

        fun offerVideo(frame: VoiceControlAction.VideoFrame) {
            if (usingLive) live.videoSender.offer(frame)
        }

        fun stop() {
            if (usingLive) live.end() else realtime.stop()
        }

        suspend fun exportTranslationAudio() = realtime.exportTranslationAudio()
    }
