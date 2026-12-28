package com.gaiaframework.code

import com.gaiaframework.code.media.CodeAttachment
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.UUID

class CodeAttachmentsTest {
    private val file = CodeAttachment(UUID.randomUUID().toString(), "map.png", "image/png", 196_613)
    private val info = Json.encodeToString(file)
    private val task =
        """{"id":"demo","title":"Map","repository":"Map","branch":"main","host":"managed","model":"A",
            "state":"review","version":1,"updatedAt":"now","history":[{"prompt":"Look","attachments":[$info]}]}"""

    @Test
    fun streamsBoundedChunksAndLoadsByTask() =
        runTest {
            val source = ByteArray(file.size) { it.toByte() }
            val stored = ByteArrayOutputStream()
            val progress = mutableListOf<Int>()
            val code =
                CodeClient { path, request ->
                    if (request != null) {
                        assertEquals("code/attachments", path)
                        val data = Json.parseToJsonElement(request).jsonObject
                        assertEquals(file.id, data.getValue("id").jsonPrimitive.content)
                        assertEquals(stored.size().toString(), data.getValue("offset").jsonPrimitive.content)
                        stored.write(Base64.getDecoder().decode(data.getValue("data").jsonPrimitive.content))
                        val receipt = if (stored.size() == file.size) info else "null"
                        CodeReply(200, """{"offset":${stored.size()},"attachment":$receipt}""")
                    } else {
                        val offset = path.substringAfter("offset=").toInt()
                        assertEquals("code/sessions/map%20review/attachments/${file.id}?offset=$offset", path)
                        val next = (offset + 196_608).coerceAtMost(file.size)
                        val base64 = Base64.getEncoder().encodeToString(stored.toByteArray().copyOfRange(offset, next))
                        CodeReply(200, """{"data":"$base64","offset":$next,"done":${next == file.size}}""")
                    }
                }
            code.attachments.upload(file, source.inputStream()) { progress.add(it) }
            assertEquals(listOf(196_608, file.size), progress)
            val loaded = ByteArrayOutputStream()
            code.attachments.download("map review", file) { loaded.write(it) }
            assertArrayEquals(source, loaded.toByteArray())
        }

    @Test
    fun attachesOnlyReferencesAndKeepsLegacyTextRequestsUnchanged() =
        runTest {
            val code =
                CodeClient { path, body ->
                    when (path) {
                        "code/capabilities" -> CodeReply(200, """{"enabled":true,"version":1,"mediaInputs":{"A":["image"]}}""")
                        else -> {
                            if (body != null) {
                                val value = Json.parseToJsonElement(body).jsonObject
                                if (value.getValue("prompt").jsonPrimitive.content == "Text") {
                                    assertFalse(value.containsKey("attachmentIds"))
                                } else {
                                    assertEquals(
                                        file.id,
                                        value
                                            .getValue("attachmentIds")
                                            .jsonArray
                                            .single()
                                            .jsonPrimitive.content,
                                    )
                                    assertFalse(body.contains("map.png"))
                                }
                            }
                            CodeReply(200, task)
                        }
                    }
                }
            assertEquals(listOf("image"), code.capabilities().mediaInputs["A"])
            val ids = listOf(file.id)
            val saved = code.submit(CodeCommand.Start("r", "Look", attachmentIds = ids))
            assertEquals(
                file,
                saved.history
                    .single()
                    .attachments
                    .single(),
            )
            code.submit(CodeCommand.Turn(saved, "Look", attachmentIds = ids))
            val active = saved.copy(state = "running", attempt = "attempt")
            code.submit(CodeCommand.Queue(active, "Look", attachmentIds = ids))
            code.submit(CodeCommand.Start("r", "Text"))
            assertTrue(runCatching { code.submit(CodeCommand.Turn(saved, "Look", attachmentIds = ids + ids)) }.isFailure)
        }

    @Test
    fun rejectsInvalidFilesAndInconsistentProgress() =
        runTest {
            val uploads = mutableListOf<String>()
            val code =
                CodeClient { path, _ ->
                    uploads.add(path)
                    CodeReply(200, """{"offset":0,"data":"AQ==","done":false}""")
                }
            assertFalse(file.copy(name = "../map.png").valid)
            assertFalse(file.copy(mimeType = "image/svg+xml").valid)
            assertFalse(file.copy(size = Int.MAX_VALUE).valid)
            assertTrue(runCatching { code.attachments.download("task", file.copy(id = "../")) {} }.isFailure)
            assertTrue(runCatching { code.attachments.upload(file, byteArrayOf(1).inputStream()) }.isFailure)
            assertTrue(uploads.isEmpty())
            assertTrue(runCatching { code.attachments.download("task", file) {} }.isFailure)
            assertTrue(runCatching { code.attachments.upload(file, ByteArray(file.size).inputStream()) }.isFailure)
            assertEquals(2, uploads.size)
        }
}
