package com.gaiaframework.gaia.core.network.auth

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.util.UUID

/** One negotiated connection. Proofs are memory-only and released on acknowledgment or disposal. */
class WebSocketRenewalClient(
    private val scope: CoroutineScope,
    private val json: Json,
    private val exchange: suspend (String) -> WebSocketRenewalGrant,
    private val send: (String) -> Boolean,
    private val failed: () -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val gate = Any()
    private var current: Challenge? = null
    private var pending: Pending? = null
    private var operation: Job? = null
    private var timer: Job? = null
    private var deadline: Job? = null
    private var disposed = false
    private var failures = 0

    val negotiated: Boolean get() = synchronized(gate) { current != null && !disposed }

    fun consume(text: String): Boolean {
        val event = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()

        return consume(event)
    }

    fun consume(event: JsonObject?): Boolean {
        if (event == null) return false

        val type = event.text("type")

        if (type != "connection.auth.challenge" && type != "connection.auth.renewed") return false
        synchronized(gate) { if (!disposed) receive(type, event) }
        return true
    }

    private fun receive(
        type: String?,
        event: JsonObject,
    ) {
        val challenge = readChallenge(event["payload"] as? JsonObject)

        if (challenge == null) {
            fail()
            return
        }

        val previous = current

        if (type == "connection.auth.challenge" && previous == null) accept(challenge)

        val matchingCommand = type == "connection.auth.renewed" && pending?.id == event.text("id")

        if (matchingCommand && previous != null && challenge.follows(previous)) {
            pending = null
            failures = 0
            accept(challenge)
        }
    }

    fun credentialsRefreshed(expiresAt: Long) =
        synchronized(gate) {
            if (!disposed && pending == null && (current?.expiresAt ?: Long.MAX_VALUE) < expiresAt) renew()
        }

    fun dispose() =
        synchronized(gate) {
            disposed = true
            timer?.cancel()
            deadline?.cancel()
            operation?.cancel()
            current = null
            pending = null
        }

    private fun accept(value: Challenge) {
        current = value
        deadline?.cancel()

        val remaining = value.expiresAt - now()

        if (remaining <= 0) {
            fail()
            return
        }
        deadline =
            scope.launch {
                delay(remaining)
                synchronized(gate) { fail() }
            }
        schedule((remaining - minOf(60_000, remaining / 5)).coerceAtLeast(1_000))
    }

    private fun renew() {
        val snapshot = current ?: return

        if (disposed || operation?.isActive == true) return
        operation =
            scope.launch {
                val result = runCatching { withTimeout(10_000) { exchange(snapshot.challenge) } }
                synchronized(gate) {
                    if (disposed || current !== snapshot) return@synchronized
                    result.fold(onSuccess = ::receivedGrant, onFailure = { retryExchange() })
                }
            }
    }

    private fun receivedGrant(grant: WebSocketRenewalGrant) {
        if (grant.grant.isBlank() || grant.grant.length > MAX_PROOF || grant.expiresAt <= now()) {
            retryExchange()
        } else {
            pending = Pending(UUID.randomUUID().toString(), grant.grant, grant.expiresAt)
            deliver()
        }
    }

    private fun retryExchange() {
        failures++
        if (failures >= 3) fail() else schedule(2_000)
    }

    private fun deliver() {
        val command = pending ?: return

        if (disposed) return
        if (command.expiresAt <= now() || command.deliveries >= 3) {
            fail()
            return
        }
        command.deliveries++

        val message =
            buildJsonObject {
                put("type", "connection.auth.renew")
                put("id", command.id)
                putJsonObject("payload") { put("grant", command.grant) }
            }.toString()
        if (!send(message)) {
            fail()
            return
        }

        if (pending === command) schedule(3_000)
    }

    private fun schedule(milliseconds: Long) {
        timer?.cancel()
        timer =
            scope.launch {
                delay(milliseconds)
                synchronized(gate) { if (pending != null) deliver() else renew() }
            }
    }

    private fun fail() {
        if (disposed) return
        dispose()
        failed()
    }

    private class Pending(
        val id: String,
        val grant: String,
        val expiresAt: Long,
        var deliveries: Int = 0,
    )

    private fun readChallenge(value: JsonObject?): Challenge? {
        value ?: return null
        val id = value.text("connectionId")?.takeIf { it.isNotBlank() && it.length <= 128 } ?: return null
        val revision = (value["revision"] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }
        val expiresAt = (value["expiresAt"] as? JsonPrimitive)?.longOrNull?.takeIf { it > 0 }
        val proof = value.text("challenge")?.takeIf { it.isNotBlank() && it.length <= MAX_PROOF } ?: return null

        return if (revision != null && expiresAt != null) {
            Challenge(id, revision, expiresAt, proof)
        } else {
            null
        }
    }

    private companion object {
        const val MAX_PROOF = 12_000
    }
}

private fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private class Challenge(
    val connectionId: String,
    val revision: Long,
    val expiresAt: Long,
    val challenge: String,
) {
    fun follows(previous: Challenge): Boolean =
        connectionId == previous.connectionId && revision == previous.revision + 1 && expiresAt > previous.expiresAt
}
