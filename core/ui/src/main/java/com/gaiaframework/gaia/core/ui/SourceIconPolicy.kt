package com.gaiaframework.gaia.core.ui

import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import java.io.IOException
import java.net.Proxy
import java.net.URI
import java.net.URLDecoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/** Optional provider icons are fetched only from bounded, credential-free public HTTPS URLs. */
internal object SourceIconPolicy {
    const val MAX_BYTES = 256L * 1024
    private val sensitiveQuery =
        Regex(
            "(?:^(?:sig|key)$|token|secret|password|signature|credential|api[-_]?key|authorization|x-amz-|x-goog-)",
            RegexOption.IGNORE_CASE,
        )

    fun allows(value: String): Boolean =
        value.length <= 2048 &&
            value.none { it.code <= 32 || it.code == 127 } &&
            WebSourceLinkPolicy.allows(value) &&
            runCatching {
                val uri = URI(value)
                uri.scheme.equals("https", ignoreCase = true) &&
                    uri.port in setOf(-1, 443) &&
                    uri.rawQuery.orEmpty().split('&').none {
                        sensitiveQuery.containsMatchIn(URLDecoder.decode(it.substringBefore('='), "UTF-8"))
                    }
            }.getOrDefault(false)

    fun url(value: String): String? = value.takeIf(::allows)?.substringBefore('#')

    fun publicDns(delegate: Dns = Dns.SYSTEM): Dns =
        Dns { hostname ->
            val addresses = delegate.lookup(hostname)

            if (addresses.isEmpty() || addresses.any { !WebSourceLinkPolicy.publicAddress(it) }) {
                throw UnknownHostException("Source icon address is unavailable")
            }

            addresses
        }
}

/** A separate client: no session interceptors, cookies, credentials, proxy, redirects or disk cache. */
internal fun sourceIconHttpClient(): OkHttpClient =
    OkHttpClient
        .Builder()
        .dns(SourceIconPolicy.publicDns())
        .proxy(Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(5, TimeUnit.SECONDS)
        .addInterceptor(SourceIconResponsePolicy)
        .build()

internal object SourceIconResponsePolicy : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()

        if (!SourceIconPolicy.allows(request.url.toString())) throw IOException("Source icon URL is unavailable")

        val response = chain.proceed(request)
        val body = response.body
        val supportedType = body.contentType()?.type == "image"

        if (!response.isSuccessful || !supportedType || body.contentLength() > SourceIconPolicy.MAX_BYTES) {
            response.close()
            throw IOException("Source icon response is unavailable")
        }

        return response.newBuilder().body(BoundedIconBody(body)).build()
    }
}

private class BoundedIconBody(
    private val body: ResponseBody,
) : ResponseBody() {
    private val bounded =
        object : ForwardingSource(body.source()) {
            private var total = 0L

            override fun read(
                sink: Buffer,
                byteCount: Long,
            ): Long {
                val read = super.read(sink, minOf(byteCount, SourceIconPolicy.MAX_BYTES - total + 1))

                if (read > 0) total += read
                if (total > SourceIconPolicy.MAX_BYTES) throw IOException("Source icon exceeds the size limit")

                return read
            }
        }.buffer()

    override fun contentType() = body.contentType()

    override fun contentLength() = body.contentLength()

    override fun source() = bounded
}
