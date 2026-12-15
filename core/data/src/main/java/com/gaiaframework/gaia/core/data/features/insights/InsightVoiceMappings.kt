package com.gaiaframework.gaia.core.data.features.insights

import com.gaiaframework.gaia.core.model.insights.InsightVoiceOffer
import com.gaiaframework.gaia.core.network.dto.insights.VoiceOfferDto

private val offerIdPattern = Regex("[a-fA-F0-9]{8}(-[a-fA-F0-9]{4}){3}-[a-fA-F0-9]{12}")

internal fun VoiceOfferDto.toOffer(allowBriefing: Boolean): InsightVoiceOffer? =
    when {
        briefing != null -> null
        announcement == InsightVoiceOffer.GENERIC && offerId == null -> InsightVoiceOffer.Generic
        allowBriefing && announcement == InsightVoiceOffer.BRIEFING -> briefingOffer()
        else -> null
    }

private fun VoiceOfferDto.briefingOffer(): InsightVoiceOffer.Briefing? {
    val id = offerId?.takeIf { it.matches(offerIdPattern) } ?: return null
    val size = count?.takeIf { it in 1..5 } ?: return null
    return InsightVoiceOffer.Briefing(id, size)
}

internal fun VoiceOfferDto.audioText(accepted: Boolean): String? {
    if (!accepted || announcement != null || offerId != null) return null
    return briefing?.takeIf { it.isNotBlank() && it.length <= 1200 && '\u0000' !in it }
}
