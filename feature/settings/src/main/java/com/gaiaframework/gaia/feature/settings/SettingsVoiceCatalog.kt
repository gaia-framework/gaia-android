package com.gaiaframework.gaia.feature.settings

import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.RealtimeProvider
import com.gaiaframework.gaia.core.model.SpeechVoice
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.model.resolveVoiceModel

data class SettingsVoiceCatalog(
    val speechVoices: List<SpeechVoice> = emptyList(),
    val providers: List<RealtimeProvider> = emptyList(),
    val models: List<VoiceModel> = emptyList(),
    val speechLoading: Boolean = true,
    val realtimeLoading: Boolean = true,
    val speechFailed: Boolean = false,
    val realtimeFailed: Boolean = false,
) {
    fun modelsFor(provider: String): List<VoiceModel> = models.filter { it.provider == provider }

    fun selectedModel(settings: AppSettings): VoiceModel? {
        val default = providers.firstOrNull { it.name == settings.realtimeProvider }?.defaultModel
        return resolveVoiceModel(models, settings.realtimeProvider, settings.realtimeModel, default)
    }
}
