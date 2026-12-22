package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.IntegrationCalendar
import com.gaiaframework.gaia.core.model.MediaExport
import com.gaiaframework.gaia.core.model.MicrosoftIntegrationAccounts
import com.gaiaframework.gaia.core.model.MicrosoftIntegrationStart
import com.gaiaframework.gaia.core.model.MicrosoftIntegrationTransaction

interface MicrosoftIntegrationRepository {
    suspend fun accounts(): MicrosoftIntegrationAccounts

    suspend fun start(
        capabilities: List<String>,
        redirectUri: String,
        providerAccountId: String?,
    ): MicrosoftIntegrationStart

    suspend fun transaction(txnId: String): MicrosoftIntegrationTransaction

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
