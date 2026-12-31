package com.gaiaframework.gaia.core.network.code

import com.gaiaframework.code.CodeClient
import com.gaiaframework.code.CodeReply
import com.gaiaframework.code.CodeSessions
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Url

// OkHttp follows 503 with Retry-After: 0 even when connection retries are disabled.
// Stop this follow-up for Code mutations, preserving normal 401 authentication and GETs.
internal val codeRetryPolicy =
    Interceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        if (request.method == "POST" && response.code == 503) {
            response.newBuilder().removeHeader("Retry-After").build()
        } else {
            response
        }
    }

private interface CodeApi {
    @GET
    suspend fun read(
        @Url path: String,
    ): Response<ResponseBody>

    @POST
    suspend fun submit(
        @Url path: String,
        @Body body: RequestBody,
    ): Response<ResponseBody>
}

internal fun codeSessions(sessionTransport: Retrofit): CodeSessions {
    val api = sessionTransport.create(CodeApi::class.java)
    return CodeClient(sessionTransport.baseUrl().toString()) { path, json ->
        val response =
            if (json == null) {
                api.read(path)
            } else {
                api.submit(path, json.toRequestBody("application/json".toMediaType()))
            }
        response.errorBody()?.close()
        CodeReply(response.code(), response.body()?.use { it.string() }.orEmpty())
    }
}
