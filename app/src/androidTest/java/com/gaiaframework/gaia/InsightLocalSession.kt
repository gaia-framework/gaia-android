package com.gaiaframework.gaia

import okhttp3.OkHttpClient
import java.io.File
import java.net.URI

/** A disposable owner token, never passed in instrumentation arguments or shared storage. */
internal fun localInsightSession(
    endpoint: String,
    cache: File,
): OkHttpClient {
    require(endpoint.matches(Regex("http://127[.]0[.]0[.]1:[0-9]+/api/v1/")))
    val port = URI(endpoint).port
    require(port in 1024..65535 && port !in setOf(3000, 3001))
    val session = File(cache, "gaia-insight-owner-$port")
    val token = session.readText().trim()
    check(session.delete() && token.isNotBlank())
    return OkHttpClient
        .Builder()
        .followRedirects(false)
        .retryOnConnectionFailure(false)
        .addInterceptor { chain ->
            val request = chain.request()
            require(request.url.toString().startsWith(endpoint + "me/insights"))
            chain.proceed(request.newBuilder().header("Authorization", "Bearer $token").build())
        }.build()
}
