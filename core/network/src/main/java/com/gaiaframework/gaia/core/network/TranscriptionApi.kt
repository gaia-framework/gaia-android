package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.network.dto.TranscriptionCapabilitiesDto
import retrofit2.http.GET

fun interface TranscriptionApi {
    @GET("audio/speech/stt/capabilities")
    suspend fun capabilities(): TranscriptionCapabilitiesDto
}
