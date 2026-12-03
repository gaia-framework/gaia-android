package com.gaiaframework.gaia.core.network.auth

import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

data class DiscoveredServer(val website: String, val issuer: String, val apiBase: String) {
    fun validate() {
        require(website == ServerDiscovery.origin(website) && issuer == ServerDiscovery.origin(issuer))
        ServerDiscovery.validateApiBase(apiBase, issuer)
    }
}

class UnsupportedAndroidCallback : IOException("This server has not enabled the sign-in callback for this GAIA app.")

class ServerDiscovery(private val loginCallback: String) {
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun discover(address: String): DiscoveredServer {
        val input = address.trim()
        val origin = origin(if ("://" in input) input else "https://$input")
        val server = fetch(origin)
        require(origin == server.website || origin == server.issuer) { "The website is not listed by this GAIA server." }
        return server
    }

    suspend fun confirm(reviewed: DiscoveredServer) {
        require(fetch(reviewed.issuer) == reviewed) { "The account server returned different connection settings." }
    }

    private suspend fun fetch(origin: String): DiscoveredServer = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$origin/.well-known/oauth-authorization-server").header("Accept", "application/json").build()
        client.newCall(request).execute().use { response ->
            if (response.code != 200) throw IOException("The website did not return GAIA connection settings.")
            val source = response.body.source()
            if (source.request(MAX_BYTES + 1)) throw IOException("GAIA connection settings exceed the size limit.")
            parse(source.readUtf8(), loginCallback)
        }
    }

    internal companion object {
        private const val MAX_BYTES = 65536L
        private val json = Json { ignoreUnknownKeys = true }
        private val segment = Regex("[A-Za-z0-9._~-]+")

        fun parse(body: String, loginCallback: String): DiscoveredServer {
            val document = json.decodeFromString<DiscoveryDocument>(body)
            val mobile = document.mobile
            require(mobile?.version == 1 && mobile.androidLogin == "verified_app_link_v1" && "S256" in document.methods) {
                "Enable Android app discovery on this GAIA server."
            }
            if (loginCallback == "https://app.example.test/oauth/native/android/callback" ||
                loginCallback == "https://example.ngrok.app/oauth/native/android/callback" || loginCallback !in mobile.androidRedirectUris
            ) {
                throw UnsupportedAndroidCallback()
            }
            val profile = DiscoveredServer(mobile.website.removeSuffix("/"), document.issuer, mobile.apiBase)
            profile.validate()
            val api = profile.apiBase
            require(document.authorize == "$api/oauth/authorize" && document.token == "$api/oauth/token")
            require(document.revoke == "$api/oauth/revoke")
            return profile
        }

        fun validateApiBase(api: String, issuer: String) {
            if (api == issuer) return
            require(origin(api) == issuer && api.startsWith("$issuer/"))
            require(api.removePrefix("$issuer/").split('/').all { segment.matches(it) && it != "." && it != ".." })
        }

        fun origin(value: String): String {
            val uri = URI(value)
            require(uri.scheme == "https" && !uri.host.isNullOrBlank())
            require(uri.rawUserInfo == null && uri.rawFragment == null && uri.rawQuery == null)
            require(uri.port == -1 || uri.port in 1..65535)
            return "https://${uri.host.lowercase()}" + if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
        }
    }
}

@Serializable
private data class DiscoveryDocument(
    val issuer: String,
    @SerialName("authorization_endpoint") val authorize: String,
    @SerialName("token_endpoint") val token: String,
    @SerialName("revocation_endpoint") val revoke: String,
    @SerialName("code_challenge_methods_supported") val methods: List<String>,
    @SerialName("gaia_mobile") val mobile: NativeMetadata? = null,
)

@Serializable
private data class NativeMetadata(
    val version: Int,
    @SerialName("android_login") val androidLogin: String? = null,
    @SerialName("android_redirect_uris") val androidRedirectUris: List<String> = emptyList(),
    @SerialName("frontend_url") val website: String,
    @SerialName("api_base_url") val apiBase: String,
)
