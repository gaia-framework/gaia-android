package com.gaiaframework.gaia.core.model.insights

sealed class InsightVoiceOffer(
    val prompt: String,
) {
    data object Generic : InsightVoiceOffer(GENERIC)

    data class Briefing(
        val id: String,
        val count: Int,
    ) : InsightVoiceOffer(BRIEFING)

    companion object {
        const val GENERIC = "There is a time-sensitive item in your Insights. Would you like to review it?"
        const val BRIEFING = "I have a short briefing for you. Would you like to hear it?"
    }
}
