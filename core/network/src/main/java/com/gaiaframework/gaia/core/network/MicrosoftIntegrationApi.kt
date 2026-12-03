package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.IntegrationCalendarsDto
import com.gaiaframework.gaia.core.network.dto.IntegrationDefaultCalendarDto
import com.gaiaframework.gaia.core.network.dto.MicrosoftIntegrationAccountsDto
import com.gaiaframework.gaia.core.network.dto.MicrosoftIntegrationCapabilitiesDto
import com.gaiaframework.gaia.core.network.dto.MicrosoftIntegrationDefaultDto
import com.gaiaframework.gaia.core.network.dto.MicrosoftIntegrationStartDto
import com.gaiaframework.gaia.core.network.dto.MicrosoftIntegrationStartResponseDto
import com.gaiaframework.gaia.core.network.dto.MicrosoftIntegrationTransactionDto
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface MicrosoftIntegrationApi {
    @POST("integrations/microsoft/oauth/start")
    suspend fun start(
        @Body body: MicrosoftIntegrationStartDto,
    ): MicrosoftIntegrationStartResponseDto

    @GET("integrations/microsoft/oauth/transactions/{txnId}")
    suspend fun transaction(
        @Path("txnId") txnId: String,
    ): MicrosoftIntegrationTransactionDto

    @GET("integrations/microsoft/accounts")
    suspend fun accounts(): MicrosoftIntegrationAccountsDto

    @PATCH("integrations/microsoft/accounts/{id}")
    suspend fun capabilities(
        @Path("id") id: String,
        @Body body: MicrosoftIntegrationCapabilitiesDto,
    )

    @PUT("integrations/microsoft/defaults/{service}")
    suspend fun default(
        @Path("service") service: String,
        @Body body: MicrosoftIntegrationDefaultDto,
    )

    @DELETE("integrations/microsoft/accounts/{id}")
    suspend fun disconnect(
        @Path("id") id: String,
    )

    @GET("integrations/microsoft/accounts/{id}/calendars")
    suspend fun calendars(
        @Path("id") id: String,
        @Query("pageToken") pageToken: String? = null,
    ): IntegrationCalendarsDto

    @PUT("integrations/microsoft/accounts/{id}/default-calendar")
    suspend fun defaultCalendar(
        @Path("id") id: String,
        @Body body: IntegrationDefaultCalendarDto,
    )
}
