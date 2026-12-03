package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IntegrationDownloadTest {
    private val endpoint = "https://gaia.example/api/v1/"
    private val file = IntegrationDownload("google", "a".repeat(32))

    @Test
    fun onlyCanonicalPathsOrExactConfiguredUrlsAreAccepted() {
        val url = endpoint.trimEnd('/') + file.path
        assertEquals(file, IntegrationDownload.parse(url, endpoint))
        listOf(
            "https://other.example" + file.path,
            url + "?token=1",
            url + "#other",
            url + "/",
            url.replace("/api/", "/else/../api/"),
            "https://user@gaia.example/api/v1" + file.path,
        ).forEach { assertNull(IntegrationDownload.parse(it, endpoint)) }
    }

    @Test
    fun punctuationWrappedCanonicalPathsProduceOneSaveAction() {
        val text = RunContent("text", text = "Download: (" + file.path + "), or " + file.path + ".")
        assertEquals(listOf(IntegrationFileAction(file)), integrationFileActions(listOf(text), endpoint))
    }

    @Test
    fun markdownPlainTextAndCompletedReceiptsResolveOnce() {
        val receipt =
            """{"value":{"status":"download_ready","download":{"id":"REFID","name":"Report.pdf","url":"REFPATH"}}}"""
                .replace("REFID", file.id)
                .replace("REFPATH", file.path)
        val tool = RunContent("tool_invocation", status = "completed", displayResult = Json.parseToJsonElement(receipt))
        val text = RunContent("text", text = "[Quarterly report](" + file.path + ") " + file.path)
        assertEquals(listOf(IntegrationFileAction(file, "Quarterly report")), integrationFileActions(listOf(tool, text, tool), endpoint))
        assertEquals(listOf(IntegrationFileAction(file, "Report.pdf")), integrationFileActions(listOf(tool), endpoint))
        val mismatched = tool.copy(displayResult = Json.parseToJsonElement(receipt.replaceFirst(file.id, "invalid")))
        assertEquals(
            emptyList<IntegrationFileAction>(),
            integrationFileActions(listOf(tool.copy(status = "running"), mismatched), endpoint),
        )
    }
}
