package com.gaiaframework.gaia.feature.settings

import com.gaiaframework.gaia.core.domain.features.RealtimeRepository
import com.gaiaframework.gaia.core.domain.features.SpeechRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceRepository
import com.gaiaframework.gaia.core.model.RealtimeProvider
import com.gaiaframework.gaia.core.model.SpeechVoice
import com.gaiaframework.gaia.core.model.VoiceModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import javax.inject.Inject

class SettingsVoiceCatalogLoader
    @Inject
    constructor(
        private val realtimeRepository: RealtimeRepository,
        private val speechRepository: SpeechRepository,
        private val voiceRepository: VoiceRepository,
    ) {
        suspend fun speechVoices(): List<SpeechVoice> = speechRepository.voices()

        suspend fun realtimeOptions(): Pair<List<RealtimeProvider>, List<VoiceModel>> =
            coroutineScope {
                val providers = async { realtimeRepository.providers() }
                val models = async { voiceRepository.models() }
                providers.await() to models.await().filter { it.configured && it.compatible }
            }
    }
