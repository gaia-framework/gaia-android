package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class NativeImageContractsTest {
    @Test fun `session restoration preserves recent exports until authentication is known`() {
        assertEquals(false, AuthSessionState.Restoring.shouldClearPrivateMedia)
        assertEquals(false, AuthSessionState.SignedIn(100, 1).shouldClearPrivateMedia)
        assertEquals(true, AuthSessionState.SignedOut.shouldClearPrivateMedia)
        assertEquals(true, AuthSessionState.Authorizing.shouldClearPrivateMedia)
        assertEquals(true, AuthSessionState.RecoverableError("fixture").shouldClearPrivateMedia)
    }

    @Test fun `ambiguous sparse aliases never inherit an arbitrary canonical owner`() {
        for (type in listOf("image", "tool_invocation")) {
            val sparse = RunContent(type, contentItemId = "shared", status = "completed")
            val first = if (type == "image") sparse.copy(mediaId = "a") else sparse.copy(toolInvocationId = "a")
            val second = if (type == "image") sparse.copy(mediaId = "b") else sparse.copy(toolInvocationId = "b")
            assertEquals(listOf(first, second, sparse), RunContentReconciliation.upsert(listOf(first, second), sparse))
            assertEquals(listOf(first, second, sparse), RunContentReconciliation.upsert(listOf(first, second, sparse), sparse))
        }
    }

    @Test fun `shared content IDs never collapse different canonical tools or images`() {
        for ((first, second) in listOf(
            RunContent("tool_invocation", contentItemId = "shared", toolInvocationId = "a") to
                RunContent("tool_invocation", contentItemId = "shared", toolInvocationId = "b"),
            RunContent("image", contentItemId = "shared", mediaId = "a") to
                RunContent("image", contentItemId = "shared", mediaId = "b"),
        )) {
            assertEquals(listOf(first, second), RunContentReconciliation.upsert(listOf(first), second))
        }
    }

    @Test fun `blank canonical IDs are missing aliases rather than permanent identity`() {
        val sparse = RunContent("tool_invocation", contentItemId = "content", toolInvocationId = "", status = "started")
        val canonical = sparse.copy(toolInvocationId = "call", status = "completed")
        assertEquals("call", RunContentReconciliation.upsert(listOf(sparse), canonical).single().toolInvocationId)
        val image = RunContent("image", contentItemId = "content", mediaId = "saved")
        assertEquals("saved", RunContentReconciliation.upsert(listOf(image), image.copy(mediaId = " ")).single().mediaId)
    }

    @Test fun `sparse content ID image updates retain saved identity and metadata`() {
        val image =
            RunContent(
                "image",
                contentItemId = "content",
                mediaId = "saved",
                url = "https://old",
                fileName = "image.webp",
                mimeType = "image/webp",
                fileSize = 100L,
                urlExpiresAt = "later",
            )
        val merged =
            RunContentReconciliation
                .upsert(
                    listOf(image),
                    RunContent("image", contentItemId = "content", url = "https://new"),
                ).single()
        assertEquals(image.copy(url = "https://new"), merged)
        assertEquals("image:saved", RunContentReconciliation.identity(merged))
    }

    @Test fun `producing invocation and its image have separate keys even with shared content id`() {
        val tool = RunContent("tool_invocation", toolInvocationId = "call", contentItemId = "shared", status = "completed")
        val image = RunContent("image", toolInvocationId = "call", contentItemId = "shared", mediaId = "image")
        val content = RunContentReconciliation.upsert(listOf(tool), image)
        assertEquals(listOf(tool, image), content)
        assertEquals(listOf("tool:call", "image:image"), content.map(RunContentReconciliation::identity))
    }

    @Test fun `content id aliases sparse invocation updates without duplicating output`() {
        val first = RunContent("tool_invocation", contentItemId = "content", status = "started", functionName = "edit_image")
        val next = RunContent("tool_invocation", contentItemId = "content", toolInvocationId = "call", status = "completed")
        val merged = RunContentReconciliation.upsert(listOf(first), next).single()
        assertEquals("call", merged.toolInvocationId)
        assertEquals("edit_image", merged.functionName)
        assertEquals("completed", merged.status)
    }

    private fun result(
        function: String = "generate_image",
        status: String = "completed",
        json: String = """{"images":[{"mediaId":"a","mimeType":"image/webp"},{"mediaId":"a"},{"mediaId":"b"}]}""",
    ) = RunContent(
        "tool_invocation",
        functionName = function,
        status = status,
        toolInvocationId = "call",
        displayResult = Json.parseToJsonElement(json),
    )

    @Test fun `completed results deduplicate IDs in order and label both operations`() {
        assertEquals(listOf("a", "b"), ImageResultProjection.images(result()).map { it.mediaId })
        assertEquals("Generated images", ImageResultProjection.heading(result()))
        assertEquals("Edited images", ImageResultProjection.heading(result("edit_image")))
    }

    @Test fun `only a completed layerize result with a single image can open its saved document`() {
        val payload = """{"value":{"layerDocumentId":"receipt","images":[{"mediaId":"scene","mimeType":"image/png"}]}}"""
        val layered = result("layerize_image", json = payload)
        val image = ImageResultProjection.images(layered).single()
        assertEquals("scene", image.mediaId)
        assertEquals("receipt", image.layerDocumentId)
        assertEquals("Layered image", ImageResultProjection.heading(layered))
        assertEquals(RunContent(type = "image", mediaId = "scene"), image.runContent())
        assertNull(ImageResultProjection.images(result("edit_image", json = payload)).single().layerDocumentId)
        assertNull(ImageResultProjection.heading(layered.copy(status = "failed")))
        assertNull(ImageResultProjection.heading(result("layerize_image", json = payload.replace("receipt", ""))))
        assertNull(ImageResultProjection.heading(result("layerize_image", json = payload.replace("receipt", "a".repeat(129)))))
        assertNull(ImageResultProjection.heading(result("layerize_image", json = payload.replace("scene", "untrusted/image"))))
        val ambiguous = payload.replace("}]", """},{"mediaId":"scene"}]""")
        assertNull(ImageResultProjection.heading(result("layerize_image", json = ambiguous)))
        assertNull(ImageResultProjection.heading(result("layerize_image")))
    }

    @Test fun `incomplete malformed unrelated and URL-only output has no heading`() {
        listOf(
            result(status = "executing"),
            result(status = "failed"),
            result("other"),
            result(json = "null"),
            result(json = """{"images":[null,{},3,{"mediaId":false},{"url":"https://example.com/a"},{"mediaId":"b","type":"audio"}]}"""),
        ).forEach {
            assertNull(ImageResultProjection.heading(it))
        }
    }

    @Test fun `sparse completion and later text never erase images`() {
        val prior = result()
        val merged =
            RunContentReconciliation.merge(
                prior,
                RunContent(
                    "tool_invocation",
                    toolInvocationId = "call",
                    status = "completed",
                    contentItemId = "persisted",
                    displayResult = JsonNull,
                ),
            )
        assertSame(prior.displayResult, merged.displayResult)
        assertEquals("persisted", merged.contentItemId)
        assertEquals(2, ImageResultProjection.images(merged).size)
        assertEquals(prior, RunContentReconciliation.merge(prior, prior.copy(status = "executing")))
    }

    @Test fun `saved reference submission carries no delivery URL or metadata`() {
        val source = SavedImageReference("image", "https://storage.example/private", "fixture.webp", "image/webp", 150, "later")
        assertEquals(RunContent("image", mediaId = "image"), source.runContent())
        assertEquals(source.urlExpiresAt, source.displayedContent().urlExpiresAt)
        assertNull(ImageResultProjection.reference(RunContent("image", url = source.url)))
    }

    @Test fun `all native Nano Banana models exclude image tools even when globally enabled`() {
        listOf("google/gemini-3.1-flash-lite-image", "google/gemini-3.1-flash-image", "google/gemini-3-pro-image").forEach { id ->
            val catalog =
                ImageCatalog(
                    chatModels = listOf(CatalogModel(id, id, "llm", false, true)),
                    tools = listOf(ToolFunction("edit_image", "", "images")),
                    editingEnabled = true,
                )
            assertTrue(ImageToolPolicy.tools(catalog, id, listOf("edit_image", "generate_image"), false).isEmpty())
            assertTrue(ImageToolPolicy.guidance(catalog, id, listOf("edit_image"), null).contains("directly"))
        }
    }

    @Test fun `assistant tools remain server-owned and editing is separately selected`() {
        val model = CatalogModel("chat", "Chat", "llm", supportsTools = true)
        val catalog =
            ImageCatalog(
                chatModels = listOf(model),
                tools = listOf(ToolFunction("edit_image", "", "images"), ToolFunction("generate_image", "", "images")),
                editingEnabled = true,
            )
        assertTrue(ImageToolPolicy.tools(catalog, "chat", listOf("edit_image"), true).isEmpty())
        assertEquals(listOf("generate_image"), ImageToolPolicy.tools(catalog, "chat", listOf("generate_image"), false))
        assertEquals(listOf("edit_image"), ImageToolPolicy.tools(catalog, "chat", listOf("edit_image", "edit_image"), false))
        assertTrue(ImageToolPolicy.tools(catalog.copy(editingEnabled = false), "chat", listOf("edit_image"), false).isEmpty())
        assertTrue(ImageToolPolicy.tools(catalog, "unknown", listOf("edit_image"), false).isEmpty())
    }

    @Test fun `all functions require an explicitly tool-capable discovered model`() {
        val selected = listOf("generate_image", "edit_image", "layerize_image", "lookup")
        val catalog =
            ImageCatalog(
                chatModels = listOf(CatalogModel("unsupported", "Chat", "llm", supportsTools = false)),
                tools = selected.map { ToolFunction(it, "", "fixture") },
                editingEnabled = true,
            )
        assertTrue(ImageToolPolicy.tools(catalog, "unsupported", selected, false).isEmpty())
        assertTrue(ImageToolPolicy.tools(catalog, "unknown", selected, false).isEmpty())
        val capable = catalog.copy(chatModels = listOf(CatalogModel("chat", "Chat", "llm", supportsTools = true)))
        assertEquals(selected, ImageToolPolicy.tools(capable, "chat", selected, false))
        assertTrue(ImageToolPolicy.guidance(capable, "chat", listOf("layerize_image"), null).contains("approval"))
        assertTrue(ImageToolPolicy.guidance(capable, "chat", selected, null, paintedSelection = true).contains("painted area"))
        assertTrue(ImageToolPolicy.guidance(capable, "chat", emptyList(), null).contains("layerize_image"))
        assertTrue(ImageToolPolicy.tools(capable.copy(discoveryFailed = true), "chat", selected, false).isEmpty())
        assertEquals(
            listOf("generate_image", "lookup"),
            ImageToolPolicy.tools(capable.copy(editingEnabled = false), "chat", selected, false),
        )
    }
}
