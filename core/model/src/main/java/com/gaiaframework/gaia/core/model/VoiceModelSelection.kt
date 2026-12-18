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
    return available.firstOrNull { it.providerModel == providerDefault }
        ?: available.firstOrNull { it.isDefault }
        ?: available.firstOrNull()
}
