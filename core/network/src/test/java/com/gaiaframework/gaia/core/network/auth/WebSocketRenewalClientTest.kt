package com.gaiaframework.gaia.core.network.auth

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WebSocketRenewalClientTest {
    @Test fun `old server leaves application events and refresh behavior unchanged`() =
        runTest {
            val fixture = Fixture(this)

            assertFalse(fixture.client.consume("{\"type\":\"voice.session.ready\"}"))

            fixture.client.credentialsRefreshed(600_000)
            advanceTimeBy(600_000)

            assertEquals(0, fixture.exchanges)
            assertEquals(0, fixture.failures)
        }

    @Test fun `two acknowledged cycles keep one connection and ignore duplicate acknowledgments`() =
        runTest {
            val f = Fixture(this)
            f.client.consume(challenge())
            repeat(2) { index ->
                f.client.credentialsRefreshed(600_000L + index * 300_000)
                runCurrent()
                val id =
                    f.messages
                        .last()["id"]!!
                        .jsonPrimitive.content
                val ack = challenge("connection.auth.renewed", index + 1, 600_000L + index * 300_000, id)
                f.client.consume(ack)
                f.client.consume(ack)

                assertTrue(f.client.negotiated)
                assertEquals(index + 1, f.exchanges)
            }

            assertEquals(0, f.failures)
            f.client.dispose()
        }

    @Test fun `unchanged credentials do not request grants`() =
        runTest {
            val f = Fixture(this)
            f.client.consume(challenge())
            f.client.credentialsRefreshed(300_000)
            runCurrent()

            assertEquals(0, f.exchanges)
            f.client.dispose()
        }

    @Test fun `lost acknowledgment repeats only the same bounded command`() =
        runTest {
            val f = Fixture(this)
            f.client.consume(challenge())
            f.client.credentialsRefreshed(600_000)
            runCurrent()
            advanceTimeBy(9_001)
            runCurrent()

            assertEquals(3, f.messages.size)
            assertEquals(1, f.messages.distinct().size)
            assertEquals(1, f.exchanges)
            assertEquals(1, f.failures)
        }

    @Test fun `crossed acknowledgment cannot extend authority`() =
        runTest {
            val f = Fixture(this)
            f.client.consume(challenge())
            f.client.credentialsRefreshed(600_000)
            runCurrent()
            f.client.consume(challenge("connection.auth.renewed", 1, 600_000, "wrong-command"))
            advanceTimeBy(9_001)
            runCurrent()

            assertEquals(1, f.failures)
        }

    @Test fun `disposal fences a late HTTP response`() =
        runTest {
            val result = CompletableDeferred<WebSocketRenewalGrant>()
            val f = Fixture(this) { result.await() }
            f.client.consume(challenge())
            f.client.credentialsRefreshed(600_000)
            runCurrent()
            f.client.dispose()
            result.complete(WebSocketRenewalGrant("proof", 10_000))
            runCurrent()

            assertTrue(f.messages.isEmpty())
            assertEquals(0, f.failures)
        }

    @Test fun `actual authority expiry wins over an in flight grant`() =
        runTest {
            val result = CompletableDeferred<WebSocketRenewalGrant>()
            val f = Fixture(this) { result.await() }
            f.client.consume(challenge(expires = 1_000))
            f.client.credentialsRefreshed(600_000)
            runCurrent()
            advanceTimeBy(1_001)
            runCurrent()
            result.complete(WebSocketRenewalGrant("late", 10_000))
            runCurrent()

            assertEquals(1, f.failures)
            assertTrue(f.messages.isEmpty())
        }

    @Test fun `grant failures are bounded without extending expiry`() =
        runTest {
            val f = Fixture(this) { error("Unavailable") }
            f.client.consume(challenge())
            f.client.credentialsRefreshed(600_000)
            runCurrent()
            advanceTimeBy(4_001)
            runCurrent()

            assertEquals(3, f.exchanges)
            assertEquals(1, f.failures)
        }

    private class Fixture(
        scope: TestScope,
        result: (suspend () -> WebSocketRenewalGrant)? = null,
    ) {
        var exchanges = 0
        var failures = 0
        val messages = mutableListOf<JsonObject>()
        val client =
            WebSocketRenewalClient(
                scope.backgroundScope,
                Json,
                exchange = {
                    exchanges++
                    result?.invoke() ?: WebSocketRenewalGrant("proof", scope.testScheduler.currentTime + 60_000)
                },
                send = { messages.add(Json.parseToJsonElement(it) as JsonObject) },
                failed = { failures++ },
                now = { scope.testScheduler.currentTime },
            )
    }

    @Test fun `decoded renewal messages preserve cycles and reject unrelated or malformed envelopes`() =
        runTest {
            val f = Fixture(this)

            assertFalse(f.client.consume(null as JsonObject?))
            assertFalse(f.client.consume(Json.parseToJsonElement("{\"type\":\"voice.audio.delta\"}") as JsonObject))
            f.client.consume(Json.parseToJsonElement(challenge()) as JsonObject)
            f.client.credentialsRefreshed(600_000)
            runCurrent()

            val id =
                f.messages
                    .last()["id"]!!
                    .jsonPrimitive.content
            f.client.consume(Json.parseToJsonElement(challenge("connection.auth.renewed", 1, 600_000, id)) as JsonObject)

            assertTrue(f.client.negotiated)
            assertEquals(1, f.exchanges)
            assertEquals(0, f.failures)
            f.client.dispose()
        }

    private fun challenge(
        type: String = "connection.auth.challenge",
        revision: Int = 0,
        expires: Long = 300_000,
        id: String = "",
    ) = """
        {"type":"$type","id":"$id","payload":{
        "connectionId":"connection-1","revision":$revision,"expiresAt":$expires,"challenge":"challenge-$revision"}}
        """.trimIndent()
}
