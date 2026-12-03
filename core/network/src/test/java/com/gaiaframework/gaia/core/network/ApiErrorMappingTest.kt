package com.gaiaframework.gaia.core.network

import com.gaiaframework.gaia.core.model.GaiaServiceException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class ApiErrorMappingTest {
    @Test
    fun `maps assurance response without exposing response body`() {
        val body =
            """{"error":"Verify with a passkey.","code":"assurance_required","secret":"do-not-copy"}"""
                .toResponseBody("application/json".toMediaType())
        val error = HttpException(Response.error<Unit>(403, body))

        val mapped: GaiaServiceException = error.toGaiaServiceException()

        assertEquals(403, mapped.statusCode)
        assertEquals("assurance_required", mapped.errorCode)
        assertEquals("Verify with a passkey.", mapped.message)
    }

    @Test
    fun `uses safe fallback for malformed response`() {
        val body = "not-json".toResponseBody("text/plain".toMediaType())
        val error = HttpException(Response.error<Unit>(502, body))

        val mapped = error.toGaiaServiceException()

        assertEquals("GAIA returned HTTP 502.", mapped.message)
    }
}
