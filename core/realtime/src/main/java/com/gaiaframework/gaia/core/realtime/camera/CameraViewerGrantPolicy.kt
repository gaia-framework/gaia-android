package com.gaiaframework.gaia.core.realtime.camera

import com.gaiaframework.gaia.core.model.CameraViewerGrant
import java.net.URI
import java.time.Instant

internal fun validCameraViewerGrant(
    grant: CameraViewerGrant,
    development: Boolean,
    now: Instant = Instant.now(),
): Boolean {
    val uri = runCatching { URI(grant.websocketUrl) }.getOrNull() ?: return false
    val allowed = validCameraEndpoint(uri, development)
    val expiry = runCatching { Instant.parse(grant.expiresAt) }.getOrNull() ?: return false
    return allowed && grant.token.isNotBlank() && expiry.isAfter(now)
}

private fun validCameraEndpoint(
    uri: URI,
    development: Boolean,
): Boolean {
    if (uri.host.isNullOrBlank() || uri.userInfo != null || uri.fragment != null) return false
    return uri.scheme == "wss" || (development && uri.scheme == "ws" && privateCameraHost(uri.host))
}

private fun privateCameraHost(host: String): Boolean {
    if (host in setOf("localhost", "127.0.0.1", "[::1]", "::1", "10.0.2.2")) return true
    val address = host.split('.').mapNotNull(String::toIntOrNull)
    if (address.size != 4 || address.any { it !in 0..255 }) return false
    return address[0] == 10 || (address[0] == 192 && address[1] == 168) || (address[0] == 172 && address[1] in 16..31)
}
