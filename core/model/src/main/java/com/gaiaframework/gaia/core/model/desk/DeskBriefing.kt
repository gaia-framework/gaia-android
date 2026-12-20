package com.gaiaframework.gaia.core.model.desk

data class DeskBriefingSchedule(
    val provider: String,
    val providerAccountId: String,
    val timeZone: String,
    val localTime: String,
    val lookbackHours: Int,
    val weekdaysOnly: Boolean,
) {
    init {
        require(provider == "google" || provider == "microsoft")
        require(providerAccountId.isNotBlank())
        require(timeZone.isNotBlank())
        require(localTime.matches(Regex("([01][0-9]|2[0-3]):[0-5][0-9]")))
        require(lookbackHours == 12 || lookbackHours == 24)
    }
}

data class DeskBriefing(
    val id: String,
    val schedule: DeskBriefingSchedule,
    val status: String,
    val checkedAt: String? = null,
    val unread: Int? = null,
    val partial: Boolean = false,
)
