package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.OwnedVoiceDto
import com.gaiaframework.gaia.core.network.dto.OwnedVoicesDto
import com.gaiaframework.gaia.core.network.dto.VoiceCloningCapabilitiesDto
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path

interface PersonalVoiceApi {
    @GET("voices/cloning")
    suspend fun capabilities(): VoiceCloningCapabilitiesDto

    @GET("voices/mine")
    suspend fun ownedVoices(): OwnedVoicesDto

    /** Each sample must use the multipart field "files" and include its original filename. */
    @Multipart
    @POST("voices/clone")
    suspend fun createVoice(
        @Part("description") description: RequestBody,
        @Part files: List<MultipartBody.Part>,
        @Part("name") name: RequestBody? = null,
        @Part("provider") provider: RequestBody? = null,
        @Part("labels") labels: RequestBody? = null,
    ): OwnedVoiceDto

    @DELETE("voices/{id}")
    suspend fun deleteVoice(
        @Path("id") id: String,
    )
}
