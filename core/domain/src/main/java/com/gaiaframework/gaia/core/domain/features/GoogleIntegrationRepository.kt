package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.GoogleIntegrationAccounts
import com.gaiaframework.gaia.core.model.GoogleIntegrationStart
import com.gaiaframework.gaia.core.model.GoogleIntegrationTransaction
import com.gaiaframework.gaia.core.model.IntegrationCalendar
import com.gaiaframework.gaia.core.model.MediaExport

interface GoogleIntegrationRepository {
    suspend fun accounts(): GoogleIntegrationAccounts

    suspend fun start(
        capabilities: List<String>,
        redirectUri: String,
        providerAccountId: String?,
    ): GoogleIntegrationStart

    suspend fun transaction(txnId: String): GoogleIntegrationTransaction

    suspend fun capabilities(
        id: String,
        enabledCapabilities: List<String>,
        includeDesk: Boolean = false,
    )

    suspend fun default(
        service: String,
        providerAccountId: String,
    )

    suspend fun disconnect(id: String)

    suspend fun download(id: String): MediaExport

    suspend fun calendars(id: String): List<IntegrationCalendar> = emptyList()

    suspend fun defaultCalendar(
        id: String,
        calendarId: String,
    ): Unit = error("Calendar selection unavailable")

    suspend fun clearDownloads()
}
