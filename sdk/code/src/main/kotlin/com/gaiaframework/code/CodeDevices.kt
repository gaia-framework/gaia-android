package com.gaiaframework.code

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.net.URI
import java.time.Instant

private val deviceId = Regex("[0-9a-f]{64}")
private val digits = Regex("[0-9]{6}")
private val signatureFormat = Regex("[A-Za-z0-9_-]{86}")

@Serializable
class DevicePolicy(
    val enabled: Boolean,
    val idleDays: Int,
    val allowUntilRemoved: Boolean = false,
)

@Serializable
class DeviceApproval(
    val id: String,
    val verificationCode: String,
    val expiresAt: String,
) {
    init {
        require(deviceId.matches(id) && digits.matches(verificationCode))
        Instant.parse(expiresAt)
    }
}

@Serializable
class PairedDevice(
    val id: String,
    val expiresAt: String,
    val state: String? = null,
    val platform: String? = null,
    val label: String? = null,
    val verificationCode: String? = null,
    val lastUsedAt: String? = null,
    val untilRemoved: Boolean = false,
    val canStayUntilRemoved: Boolean = false,
) {
    init {
        require(deviceId.matches(id))
        if (state == "pending") require(digits.matches(verificationCode.orEmpty()))
        if (!untilRemoved) Instant.parse(expiresAt)
        lastUsedAt?.let(Instant::parse)
    }
}

@Serializable
class DeviceAccess(
    val token: String,
    val expiresAt: String,
    val renewable: Boolean = false,
) {
    init {
        require(!renewable && token.matches(Regex("gc_[A-Za-z0-9_-]{43}")))
        Instant.parse(expiresAt)
    }
}

@Serializable
private class DeviceList(
    val devices: List<PairedDevice>,
)

@Serializable
private class Challenge(
    val challenge: String,
)

/** Never signs a challenge for a different key or purpose. The signing key stays in the host's protected store. */
class CodeDevices internal constructor(
    private val transport: CodeTransport,
    apiBaseUrl: String?,
) {
    val server = apiBaseUrl?.let { endpoint -> runCatching { URI(endpoint).authority?.takeUnless { '@' in it } }.getOrNull() }
    private val json = Json { ignoreUnknownKeys = true }

    private suspend inline fun <reified T> request(
        suffix: String,
        body: String? = null,
    ): T {
        val reply = transport.exchange("code/devices$suffix", body)
        if (reply.status !in 200..299) throw CodeFailure(reply.status)
        return json.decodeFromString<T>(reply.json)
    }

    suspend fun list(): List<PairedDevice> = request<DeviceList>("").devices

    suspend fun remove(device: PairedDevice): List<PairedDevice> = request<DeviceList>("", identification(device.id)).devices

    /** For a trusted device this only refreshes human verification. Never change its approved duration. */
    suspend fun approve(
        device: PairedDevice,
        untilRemoved: Boolean = false,
    ): List<PairedDevice> {
        require(device.state in setOf("pending", "trusted"))
        require(!untilRemoved || device.state == "pending" && device.canStayUntilRemoved)
        val body =
            buildJsonObject {
                put("id", device.id)
                if (device.state == "pending") {
                    put("verificationCode", requireNotNull(device.verificationCode))
                    if (untilRemoved) put("untilRemoved", true)
                }
            }
        return request<DeviceList>("/approve", body.toString()).devices
    }

    suspend fun policy(): DevicePolicy = request<DevicePolicy>("/policy").also { require(!it.enabled || it.idleDays > 0) }

    suspend fun enroll(
        publicKey: String,
        label: String,
    ): DeviceApproval {
        require(label.length in 1..60 && label.isNotBlank() && label.none(Char::isISOControl))
        require(Regex("[A-Za-z0-9_-]{87}").matches(publicKey))
        val body =
            buildJsonObject {
                put("publicKey", publicKey)
                put("platform", "android")
                put("label", label)
            }
        return request("/enroll", body.toString())
    }

    suspend fun resume(
        id: String,
        sign: suspend (String) -> String,
    ): DeviceAccess {
        val value = request<Challenge>("/challenge", identification(id)).challenge
        val prefix = "GAIA-Code-v1.$id."
        require(value.startsWith(prefix) && value.length in (prefix.length + 1)..512 && Regex("[A-Za-z0-9_.-]+").matches(value))
        return request("/resume", proof(id, value, sign(value)))
    }

    /** The offline receipt can only remove this installation. It is intentionally safe to retry after deletion. */
    suspend fun forget(
        id: String,
        signature: String,
    ) {
        val body = proof(id, removalChallenge(id), signature)
        val response = transport.exchange("code/devices/forget", body)
        if (response.status !in 200..299 && response.status != 401) throw CodeFailure(response.status)
    }

    private fun proof(
        id: String,
        challenge: String,
        signature: String,
    ): String {
        require(signatureFormat.matches(signature))
        return buildJsonObject {
            put("id", id)
            put("challenge", challenge)
            put("signature", signature)
        }.toString()
    }

    private fun identification(id: String): String {
        require(deviceId.matches(id))
        return buildJsonObject { put("id", id) }.toString()
    }

    companion object {
        fun removalChallenge(id: String): String {
            require(deviceId.matches(id))
            return "GAIA-Code-forget-v1.$id.offline"
        }
    }
}
