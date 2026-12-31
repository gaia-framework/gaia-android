package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceSelectionTest {
    @Test
    fun branchDiscoveryScopesAndEncodesTheTargetAndHandlesMissingSupport() =
        runTest {
            val client =
                CodeClient { path, body ->
                    assertEquals("code/targets/Studio%20PC/branches", path)
                    assertEquals(null, body)
                    CodeReply(200, """{"branches":["main","feature/one"],"defaultBranch":"main","truncated":true}""")
                }
            assertEquals(CodeBranches(listOf("main", "feature/one"), "main", true), client.branches("Studio PC"))
            assertEquals(null, CodeClient { _, _ -> CodeReply(404, "") }.branches("legacy"))
            val denied = CodeClient { _, _ -> CodeReply(403, "") }
            assertEquals(403, (runCatching { denied.branches("local") }.exceptionOrNull() as CodeFailure).status)
            assertTrue(runCatching { client.branches("../blocked") }.isFailure)
            assertThrows(IllegalArgumentException::class.java) { CodeBranches(listOf("main", "bad\nref"), "main") }
            assertThrows(IllegalArgumentException::class.java) { CodeBranches(listOf("main"), "other") }
            assertThrows(IllegalArgumentException::class.java) { CodeBranches(List(501) { "main" }, "main") }
        }

    @Test
    fun voiceCheckoutInspectsTheSelectedBaseBeforeStarting() =
        runTest {
            val paths = mutableListOf<String>()
            val client =
                CodeSpeech { path, _ ->
                    paths += path
                    CodeReply(200, """{"base":"${"a".repeat(40)}","changed":0,"check":true}""")
                }
            client.inspect("api")
            client.inspect("api", "feature/one+two")
            assertEquals(
                listOf("code/repositories/status?target=api", "code/repositories/status?target=api&baseBranch=feature%2Fone%2Btwo"),
                paths,
            )
        }

    @Test
    fun explicitScopeIsDistinctFromDefaultAccess() =
        runTest {
            val bodies = mutableListOf<String>()
            val client =
                CodeClient { _, body ->
                    bodies += requireNotNull(body)
                    CodeReply(
                        200,
                        """{"id":"one","title":"Look","repository":"Web","branch":"gaia/one","host":"Lab",
                            "model":"demo","state":"review","version":1,"updatedAt":"now",
                            "accessMode":"read","baseBranch":"develop","parentTaskId":"lead"}""",
                    )
                }
            client.submit(CodeCommand.Start("web", "Look"))
            val task =
                client.submit(
                    CodeCommand.Start("web", "Look", accessMode = "read", baseBranch = "develop", additionalTargetIds = emptyList()),
                )
            val base = Json.parseToJsonElement(bodies.first()).jsonObject
            val explicit = Json.parseToJsonElement(bodies.last()).jsonObject
            assertFalse(base.containsKey("additionalTargetIds") || base.containsKey("accessMode") || base.containsKey("baseBranch"))
            assertEquals("read", explicit.getValue("accessMode").jsonPrimitive.content)
            assertEquals("develop", explicit.getValue("baseBranch").jsonPrimitive.content)
            assertTrue(explicit.getValue("additionalTargetIds").jsonArray.isEmpty())
            assertEquals("lead", task.parentTaskId)
            assertEquals("develop", task.baseBranch)
            assertEquals("read", task.accessMode)
        }

    @Test
    fun voiceRejectsFullAccessAndForwardsExplicitScope() =
        runTest {
            val selected = VoiceTask("web", "one", accessMode = "read", additionalTargetIds = listOf("api"), baseBranch = "release")
            val client =
                CodeSpeech { _, body ->
                    val payload = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                    assertEquals(selected, Json.decodeFromString<VoiceTask>(payload["newTask"].toString()))
                    CodeReply(200, """{"id":"call"}""")
                }
            val speaker = SpeechChoice("provider", "reader", "violet")
            assertEquals("call", client.start(null, speaker, selected))
            assertTrue(
                runCatching {
                    client.start(
                        null,
                        speaker,
                        selected.copy(accessMode = "full"),
                    )
                }.exceptionOrNull() is IllegalArgumentException,
            )
        }

    @Test
    fun rejectsAmbiguousScope() {
        requireWorkspace("web", "workspace", null, List(15) { "api-$it" })
        listOf(listOf("web"), listOf("api", "api"), listOf(" "), List(16) { "api-$it" }).forEach {
            assertThrows(IllegalArgumentException::class.java) { requireWorkspace("web", "read", null, it) }
        }
        assertThrows(IllegalArgumentException::class.java) { requireWorkspace("web", "everything", null, null) }
    }
}
