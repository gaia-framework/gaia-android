package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.data.proto.GaiaState

internal fun GaiaState.withSpeechModelPreference(
    provider: String,
    model: String,
): GaiaState {
    require(provider.isNotBlank()) { "Choose a speech provider first." }

    val updated = toBuilder()
    if (model.isBlank()) {
        updated.removeTtsModelsByProvider(provider)
    } else {
        updated.putTtsModelsByProvider(provider, model)
    }

    return updated.build()
}
