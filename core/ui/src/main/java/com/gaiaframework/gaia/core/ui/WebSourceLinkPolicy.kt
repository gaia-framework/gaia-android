package com.gaiaframework.gaia.core.ui

import java.net.InetAddress
import java.net.URI

/** External source navigation rejects local literals and credential-bearing URLs. */
object WebSourceLinkPolicy {
    fun allows(value: String): Boolean =
        MarkdownLinkPolicy.allows(value) &&
            runCatching {
                val host =
                    URI(value)
                        .host
                        .lowercase()
                        .removePrefix("[")
                        .removeSuffix("]")
                        .trimEnd('.')

                when {
                    localHost(host) -> false
                    host.contains(':') || host.all { it.isDigit() || it == '.' } -> publicLiteral(host)
                    else -> host.contains('.')
                }
            }.getOrDefault(false)

    private fun localHost(host: String): Boolean = host == "localhost" || listOf(".localhost", ".local", ".internal").any(host::endsWith)

    private fun publicLiteral(host: String): Boolean {
        if (!host.contains(':')) {
            val octets = host.split('.')
            val canonical = octets.size == 4 && octets.all { it == "0" || (!it.startsWith('0') && it.toIntOrNull() in 1..255) }

            if (!canonical) return false
        }

        return publicAddress(InetAddress.getByName(host))
    }

    internal fun publicAddress(address: InetAddress): Boolean {
        val privateAddress =
            listOf(
                address.isAnyLocalAddress,
                address.isLoopbackAddress,
                address.isLinkLocalAddress,
                address.isSiteLocalAddress,
                address.isMulticastAddress,
            ).any { it }

        if (privateAddress) {
            return false
        }
        val bytes = address.address.map { it.toInt() and 0xff }

        return if (bytes.size == 4) {
            bytes[0] != 0 && bytes[0] < 224 && !(bytes[0] == 100 && bytes[1] in 64..127)
        } else {
            bytes[0] and 0xfe != 0xfc
        }
    }
}
