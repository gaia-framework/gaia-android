package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeDevicesTest {
    private val id = "f".repeat(64)
    private val expires = "2099-01-01T00:00:00Z"
    private val signature = "s".repeat(86)

    @Test
    fun challengeMustMatchPurposeAndDeviceBeforeSigning() =
        runTest {
            val values =
                listOf(
                    CodeDevices.removalChallenge(id),
                    "GAIA-Code-v1.${"b".repeat(64)}.proof",
                    "GAIA-Code-v1.$id.",
                    "GAIA-Code-v1.$id.unsafe/char",
                    "GAIA-Code-v1.$id.${"a".repeat(500)}",
                )
            var signed = false
            for (value in values) {
                val client = CodeClient { _, _ -> CodeReply(200, """{"challenge":"$value"}""") }
                val result =
                    runCatching {
                        client.devices.resume(id) {
                            signed = true
                            signature
                        }
                    }
                assertTrue(result.isFailure && !signed)
            }
        }

    @Test
    fun resumeSignsAUniqueChallengeAndRemovalHasASeparatePurpose() =
        runTest {
            var count = 0
            val client =
                CodeClient { path, body ->
                    when (path) {
                        "code/devices/challenge" -> {
                            assertEquals("""{"id":"$id"}""", body)
                            count++
                            CodeReply(200, """{"challenge":"GAIA-Code-v1.$id.nonce-$count"}""")
                        }
                        "code/devices/resume" -> {
                            assertEquals("""{"id":"$id","challenge":"GAIA-Code-v1.$id.nonce-$count","signature":"$signature"}""", body)
                            CodeReply(200, """{"token":"gc_${"a".repeat(43)}","expiresAt":"$expires","renewable":false}""")
                        }
                        "code/devices/forget" -> {
                            assertEquals("""{"id":"$id","challenge":"GAIA-Code-forget-v1.$id.offline","signature":"$signature"}""", body)
                            CodeReply(401, "")
                        }
                        else -> error("Unexpected route")
                    }
                }
            repeat(2) { index ->
                client.devices.resume(id) { value ->
                    assertEquals("GAIA-Code-v1.$id.nonce-${index + 1}", value)
                    signature
                }
            }
            client.devices.forget(id, signature)
            assertEquals(2, count)
        }

    @Test
    fun approvalCannotExtendDurationWithoutExplicitPolicy() =
        runTest {
            val writes = mutableListOf<String>()
            val client =
                CodeClient { _, body ->
                    writes += requireNotNull(body)
                    CodeReply(200, """{"devices":[]}""")
                }
            val pending = PairedDevice(id, expires, "pending", verificationCode = "001234")
            assertTrue(runCatching { client.devices.approve(pending, true) }.isFailure)
            client.devices.approve(pending)
            val trusted = PairedDevice(id, expires, "trusted", canStayUntilRemoved = true)
            assertTrue(runCatching { client.devices.approve(trusted, true) }.isFailure)
            client.devices.approve(trusted)
            client.devices.remove(PairedDevice(id, expires))
            assertEquals(listOf("""{"id":"$id","verificationCode":"001234"}""", """{"id":"$id"}""", """{"id":"$id"}"""), writes)
        }
}
