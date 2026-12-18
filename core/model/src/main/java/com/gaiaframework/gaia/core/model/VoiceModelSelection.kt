package com.gaiaframework.gaia.core.model

/** Resolve an inherited provider default without rewriting preferences or replacing explicit IDs. */
fun resolveVoiceModel(
    models: List<VoiceModel>,
    provider: String,
    requestedModel: String,
    providerDefault: String? = null,
): VoiceModel? {
    val available = models.filter { it.provider == provider }
    if (requestedModel.isNotBlank()) return available.firstOrNull { it.providerModel == requestedModel }

    // Realtime metadata predates Live. Older catalogs may offer GPT Live 1.2 without a default marker.
    val live = available.filter { provider == "openai" && it.configured && it.isLive }
    return live.firstOrNull { it.isDefault }
        ?: live.firstOrNull { it.providerModel == "gpt-live-1.2" }
        ?: available.firstOrNull { it.providerModel == providerDefault }
        ?: available.firstOrNull { it.isDefault }
        ?: available.firstOrNull()
}
