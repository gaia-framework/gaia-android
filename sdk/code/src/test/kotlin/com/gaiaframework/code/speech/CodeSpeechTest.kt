package com.gaiaframework.code

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodeSpeechTest {
    private val speaker = SpeechChoice("provider", "reader", "violet")

    @Test fun catalogPreservesProviderIdentityAndDropsUnusableModels() =
        runTest {
            val client =
                CodeSpeech { path, body ->
                    assertEquals("code/speech", path)
                    assertNull(body)
                    CodeReply(
                        200,
                        """{"account":"Demo","tts":[
                            {"provider":"provider","model":"reader","label":"Read","defaultVoice":"violet",
                            "voices":[{"id":"blue","label":"B"},{"id":"violet","label":"V"}]},
                            {"provider":"demo","model":"reader","label":"Read","voices":[]}
                        ]}""",
                    )
                }
            val model = client.catalog().tts.single()
            assertEquals(speaker, model.select("removed"))
            assertEquals("blue", model.select("blue").voice)
        }

    @Test fun callMetadataSurvivesTheLiveTranscriptAndReload() =
        runTest {
            val entry =
                """{"type":"transcript","id":"line","callId":"group","kind":"status","speaker":"assistant","text":"Queued."}"""
            val client =
                CodeSpeech { path, _ ->
                    when (path) {
                        "code/voice/exchange" -> CodeReply(200, """{"ready":true,"closed":false,"events":[$entry]}""")
                        "code/voice/history?sessionId=one" -> CodeReply(200, """{"messages":[$entry]}""")
                        else -> error(path)
                    }
                }
            val response = client.exchange("transport", 0)
            val live = response.events.single().transcript()
            val saved = client.history("one").single()
            assertEquals(live, saved)
            assertEquals("group", saved.callId)
            assertEquals("status", saved.kind)
        }

    @Test fun readsUseOnlyTheTurnIndexAndSelections() =
        runTest {
            val client =
                CodeSpeech { path, body ->
                    assertEquals("code/speech/read", path)
                    val data = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                    assertEquals(6, data.size)
                    assertEquals("0", data["turn"]?.jsonPrimitive?.content)
                    assertEquals("1", data["part"]?.jsonPrimitive?.content)
                    assertEquals("reader", data["model"]?.jsonPrimitive?.content)
                    CodeReply(200, """{"audio":"AAAA","mimeType":"audio/wav","parts":2}""")
                }
            assertEquals(2, client.read("task", 0, speaker, 1).parts)
        }

    @Test fun callAudioAndClipReplayStayInBodies() =
        runTest {
            val paths = mutableListOf<String>()
            val client =
                CodeSpeech { path, body ->
                    paths += path
                    val response =
                        when (path) {
                            "code/voice/start" -> {
                                val payload = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                                assertEquals("true", payload["delegate"]?.jsonPrimitive?.content)
                                assertEquals("one & two", payload["sessionId"]?.jsonPrimitive?.content)
                                assertNull(payload["githubHead"])
                                assertNull(payload["newTask"])
                                """{"id":"call"}"""
                            }
                            "code/voice/exchange" -> {
                                assertEquals("""{"id":"call","sequence":0,"pcm":"AAAA"}""", body)
                                """{"ready":true,"closed":false,"events":[
                                    {"type":"transcript","id":"row","speaker":"assistant","text":"Answer","clip":true,"at":"2026-01-01T02:00Z"}
                                ]}"""
                            }
                            "code/voice/stop" -> """{"closed":true}"""
                            "code/voice/history?sessionId=one%20%26%20two" ->
                                """{"messages":[{"id":"row","speaker":"assistant","text":"Answer","clip":true,"at":"2026-01-01T02:00Z"}]}"""
                            "code/voice/replay" -> {
                                assertEquals("""{"sessionId":"one & two","id":"row"}""", body)
                                """{"audio":"AAAA","mimeType":"audio/wav","parts":1}"""
                            }
                            else -> error(path)
                        }
                    CodeReply(200, response)
                }
            val task = "one & two"
            val id = client.start(task, speaker)
            val response = client.exchange(id, 0, "AAAA")
            client.stop(id)
            val saved = client.history(task).single()
            assertEquals("2026-01-01T02:00Z", saved.at)
            assertEquals(response.events.single().transcript(), saved)
            assertEquals("audio/wav", client.replay(task, saved.id).mimeType)
            assertEquals(5, paths.size)
        }

    @Test fun creationSendsExplicitSelectionAndGrantWithoutAnExistingTask() =
        runTest {
            val draft = VoiceTask("target", "coding-model", "low", SessionPermissions(false, true), "project")
            val client =
                CodeSpeech { path, body ->
                    assertEquals("code/voice/start", path)
                    val payload = Json.parseToJsonElement(requireNotNull(body)).jsonObject
                    assertEquals("true", payload["delegate"]?.jsonPrimitive?.content)
                    assertNull(payload["sessionId"])
                    assertEquals(draft, Json.decodeFromString<VoiceTask>(payload["newTask"].toString()))
                    CodeReply(200, """{"id":"call"}""")
                }
            assertEquals("call", client.start(null, speaker, draft))
        }

    @Test fun anInvalidLocalRevisionNeverEntersTheCall() =
        runTest {
            val client =
                CodeSpeech { path, _ ->
                    assertEquals("code/repositories/status?target=phone%20%26%20lab", path)
                    CodeReply(200, """{"base":"unconfirmed","changed":2,"check":true}""")
                }
            check(runCatching { client.inspect("phone & lab") }.isFailure)
            check(runCatching { client.start(null, speaker) }.isFailure)
            check(runCatching { client.start("task", speaker, VoiceTask("repo", "model")) }.isFailure)
        }
}
