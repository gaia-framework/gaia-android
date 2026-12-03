package com.gaiaframework.gaia.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IntegrationDownloadLinksTest {
    private val id = "a".repeat(32)
    private val microsoft = "/integrations/microsoft/downloads/$id"
    private val google = "/integrations/google/downloads/$id"

    @Test fun `actual native tool answer exposes an inline code download without rewriting model output`() {
        val reply =
            """
            GAIA (Generative AI Assistant)

            - **Status:** `download_ready`
            - **File:** `GAIA-SYNTHETIC-MS-20261024-OneDrive.txt`
            - **Size:** 70 bytes
            - **Download:** `$microsoft`
            - **Expires:** `2026-10-24T07:22:28.839Z`
            - **SHA-256:** `a7b2ebaf92f3abc8a9309d2e54ea09c89fa5088dc8fd09a42ef403cd2196798b`
            - **Source:** `microsoft-graph`
            """.trimIndent()
        assertEquals(listOf(microsoft), IntegrationDownloadLinks.paths(reply))
    }

    @Test fun `plain markdown inline code and structured receipt routes are deduplicated`() {
        val reply = "[Download]($google) `$google` $google. {\"download\":{\"url\":\"$google\"}} $microsoft"
        assertEquals(listOf(google, microsoft), IntegrationDownloadLinks.paths(reply))
    }

    @Test fun `foreign absolute encoded queried suffixed and malformed routes never become owner downloads`() {
        val invalid =
            listOf(
                "https://foreign.invalid$microsoft",
                "https://foreign.invalid/$microsoft",
                "//$microsoft",
                "$microsoft?x=1",
                "$microsoft#fragment",
                "$microsoft/extra",
                "$microsoft.json",
                "$microsoft%3Fq=1",
                "/prefix$microsoft",
                "x$microsoft",
                "$microsoft/",
                "/integrations/microsoft/downloads/${id}a",
                "/integrations/microsoft/downloads/${id.dropLast(1)}",
                "/integrations/google/downloads/%61${id.drop(1)}",
                "/integrations/other/downloads/$id",
                "https://foreign.invalid/?url=$google",
            )
        invalid.forEach { assertTrue(it, IntegrationDownloadLinks.paths(it).isEmpty()) }
    }
}
