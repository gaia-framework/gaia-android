package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.GoogleIntegrationAccountsDto
import com.gaiaframework.gaia.core.network.dto.GoogleIntegrationCapabilitiesDto
import com.gaiaframework.gaia.core.network.dto.GoogleIntegrationDefaultDto
import com.gaiaframework.gaia.core.network.dto.GoogleIntegrationStartDto
import com.gaiaframework.gaia.core.network.dto.GoogleIntegrationStartResponseDto
import com.gaiaframework.gaia.core.network.dto.GoogleIntegrationTransactionDto
import com.gaiaframework.gaia.core.network.dto.IntegrationCalendarsDto
import com.gaiaframework.gaia.core.network.dto.IntegrationDefaultCalendarDto
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface GoogleIntegrationApi {
    @POST("integrations/google/oauth/start")
    suspend fun start(
        @Body body: GoogleIntegrationStartDto,
    ): GoogleIntegrationStartResponseDto

    @GET("integrations/google/oauth/transactions/{txnId}")
    suspend fun transaction(
        @Path("txnId") txnId: String,
    ): GoogleIntegrationTransactionDto

    @GET("integrations/google/accounts")
    suspend fun accounts(): GoogleIntegrationAccountsDto

    @PATCH("integrations/google/accounts/{id}")
    suspend fun capabilities(
        @Path("id") id: String,
        @Body body: GoogleIntegrationCapabilitiesDto,
    )

    @PUT("integrations/google/defaults/{service}")
    suspend fun default(
        @Path("service") service: String,
        @Body body: GoogleIntegrationDefaultDto,
    )

    @DELETE("integrations/google/accounts/{id}")
    suspend fun disconnect(
        @Path("id") id: String,
    )

    @GET("integrations/google/accounts/{id}/calendars")
    suspend fun calendars(
        @Path("id") id: String,
        @Query("pageToken") pageToken: String? = null,
    ): IntegrationCalendarsDto

    @PUT("integrations/google/accounts/{id}/default-calendar")
    suspend fun defaultCalendar(
        @Path("id") id: String,
        @Body body: IntegrationDefaultCalendarDto,
    )
}
