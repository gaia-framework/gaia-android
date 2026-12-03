package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.AccountRemovalDto
import com.gaiaframework.gaia.core.network.dto.AccountRemovalResultDto
import com.gaiaframework.gaia.core.network.dto.DuplicateSummaryEnvelopeDto
import com.gaiaframework.gaia.core.network.dto.RemovalActionDto
import com.gaiaframework.gaia.core.network.dto.RemovalChallengeDto
import com.gaiaframework.gaia.core.network.dto.RemovalChallengeInputDto
import com.gaiaframework.gaia.core.network.dto.RemovalGoogleChallengeDto
import com.gaiaframework.gaia.core.network.dto.RemovalGoogleCompleteDto
import com.gaiaframework.gaia.core.network.dto.RemovalGoogleStartDto
import com.gaiaframework.gaia.core.network.dto.RemovalProviderDto
import com.gaiaframework.gaia.core.network.dto.RemovalTotpDto
import com.gaiaframework.gaia.core.network.dto.RemovalVerificationDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST

/** Explicit credentials keep a destructive request bound to the verified session. No automatic retries. */
interface AccountRemovalApi {
    @GET("users/me/resolve-duplicate/summary")
    suspend fun summary(
        @Header("Authorization") authorization: String,
    ): DuplicateSummaryEnvelopeDto

    @POST("users/me/deletion/request")
    suspend fun schedule(
        @Header("Authorization") authorization: String,
        @Body body: AccountRemovalDto,
    ): AccountRemovalResultDto

    @POST("users/me/resolve-duplicate")
    suspend fun duplicate(
        @Header("Authorization") authorization: String,
        @Body body: AccountRemovalDto,
    ): DuplicateSummaryEnvelopeDto

    @POST("auth/totp/step-up/start")
    suspend fun startTotp(
        @Header("Authorization") authorization: String,
        @Body body: RemovalActionDto,
    ): RemovalChallengeDto

    @POST("auth/totp/step-up/complete")
    suspend fun completeTotp(
        @Header("Authorization") authorization: String,
        @Body body: RemovalTotpDto,
    ): RemovalVerificationDto

    @POST("auth/self-service-verification/start")
    suspend fun startFederated(
        @Header("Authorization") authorization: String,
        @Body body: RemovalProviderDto,
    ): RemovalChallengeDto

    @POST("auth/self-service-verification/msentra/complete")
    suspend fun completeMicrosoft(
        @Header("Authorization") authorization: String,
        @Body body: RemovalChallengeInputDto,
    ): RemovalVerificationDto

    @POST("auth/google/challenges")
    suspend fun startGoogle(
        @Header("Authorization") authorization: String,
        @Body body: RemovalGoogleStartDto,
    ): RemovalGoogleChallengeDto

    @POST("auth/google/complete")
    suspend fun completeGoogle(
        @Header("Authorization") authorization: String,
        @Body body: RemovalGoogleCompleteDto,
    ): RemovalVerificationDto
}
