package com.gaiaframework.gaia.core.network.desktop

import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.network.di.AuthenticatedHttpClient
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener

class ComputerDesktopTransport @Inject constructor(
    @AuthenticatedHttpClient http: OkHttpClient,
    private val configuration: EnvironmentConfiguration,
) {
    private val client = http.newBuilder()
        .authenticator(Authenticator.NONE)
        .retryOnConnectionFailure(false)
        .readTimeout(0, TimeUnit.SECONDS)
        .build()

    fun request(workspaceId: String, method: String, path: String, accept: String?, body: String?): Call {
        require(workspaceId.matches(Regex("[A-Za-z0-9_-]{1,128}")))
        val prefix = "/workspaces/runs/$workspaceId"
        require(path.startsWith(prefix) && allowedRequest(method, path.removePrefix(prefix), body))

        val base = configuration.apiBaseUrl.trimEnd('/')
        val request = Request.Builder().url(base + path)
            .header("Cache-Control", "no-store")
            .apply { accept?.let { header("Accept", it) } }
            .method(method, body?.toRequestBody("application/json".toMediaType()))
            .build()
        return client.newCall(request)
    }

    fun socket(listener: WebSocketListener): WebSocket {
        val uri = URI(configuration.apiBaseUrl)
        require(uri.scheme == "https" && configuration.confirmedIssuer != null)
        val url = configuration.apiBaseUrl.toHttpUrl().newBuilder()
            .encodedPath("/session")
            .query("desktopInput=1")
            .build()
        val website = URI(configuration.webBaseUrl)
        require(website.scheme == "https" && website.userInfo == null && !website.host.isNullOrBlank())
        val origin = "${website.scheme}://${website.rawAuthority}"
        return client.newWebSocket(Request.Builder().url(url).header("Origin", origin).build(), listener)
    }

    private companion object {
        fun allowedRequest(method: String, suffix: String, body: String?): Boolean = when (method) {
            "GET" -> suffix.isEmpty() || suffix.startsWith("/gui/control?") && '#' !in suffix
            "POST" -> suffix in POST_ROUTES && body != null
            else -> false
        }

        val POST_ROUTES = setOf(
            "/gui/control", "/gui/input", "/gui/input/drag", "/gui/input/result",
            "/gui/video", "/gui/screenshot", "/gui/performance",
        )
    }
}
