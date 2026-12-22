package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class DeskBriefingDto(
    val id: String,
    val provider: String,
    val providerAccountId: String,
    val timeZone: String,
    val localTime: String,
    val lookbackHours: Int,
    val weekdaysOnly: Boolean,
    val status: String,
    val checkedAt: String? = null,
    val unread: Int? = null,
    val partial: Boolean = false,
)

@Serializable
data class DeskBriefingsDto(
    val items: List<DeskBriefingDto>,
)

@Serializable
data class DeskBriefingScheduleDto(
    val provider: String,
    val providerAccountId: String,
    val timeZone: String,
    val localTime: String,
    val lookbackHours: Int,
    val weekdaysOnly: Boolean,
)
