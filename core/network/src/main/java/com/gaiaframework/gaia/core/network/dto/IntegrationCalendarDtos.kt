package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class IntegrationCalendarDto(
    val id: String,
    val name: String,
    val timeZone: String? = null,
    val primary: Boolean = false,
    val canWrite: Boolean = false,
)

@Serializable
data class IntegrationCalendarsDto(
    val calendars: List<IntegrationCalendarDto> = emptyList(),
    val preferredCalendarId: String? = null,
    val nextPageToken: String? = null,
)

@Serializable
data class IntegrationDefaultCalendarDto(
    val calendarId: String,
)
