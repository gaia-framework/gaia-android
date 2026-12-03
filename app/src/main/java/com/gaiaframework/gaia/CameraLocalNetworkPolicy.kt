package com.gaiaframework.gaia

import java.net.InetAddress
import java.net.URI

/** Resolve on an IO dispatcher. Public signaling endpoints do not need a permission prompt. */
internal fun cameraUsesLocalNetwork(
    endpoint: String,
    resolve: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
): Boolean {
    val host = runCatching { URI(endpoint).host?.removeSurrounding("[", "]") }.getOrNull() ?: return false
    if (host.equals("localhost", true) || host.endsWith(".local", true)) return true
    return runCatching { resolve(host).any(::localCameraAddress) }.getOrDefault(false)
}

private fun localCameraAddress(address: InetAddress): Boolean =
    address.isLoopbackAddress ||
        address.isSiteLocalAddress ||
        address.isLinkLocalAddress ||
        (address.address.size == 16 && (address.address[0].toInt() and 0xfe) == 0xfc)
