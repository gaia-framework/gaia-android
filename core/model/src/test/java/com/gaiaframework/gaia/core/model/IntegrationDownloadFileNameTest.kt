package com.gaiaframework.gaia.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntegrationDownloadFileNameTest {
    @Test fun `both providers preserve supported extensions on long download names`() {
        for (name in listOf(GoogleDownloadLink::safeFileName, MicrosoftDownloadLink::safeFileName)) {
            for (extension in listOf(".txt", ".pdf", ".docx", ".gz")) {
                val result = name("a".repeat(300) + extension)
                assertEquals(120, result.length)
                assertTrue(result.endsWith(extension))
            }
            val sanitized = name("../private\\file\nname.pdf")
            assertFalse(sanitized.contains('/'))
            assertFalse(sanitized.contains('\\'))
            assertFalse(sanitized.contains('\n'))
            assertTrue(sanitized.endsWith(".pdf"))
        }
        assertEquals("google-download.bin", GoogleDownloadLink.safeFileName(null))
        assertEquals("microsoft-download.bin", MicrosoftDownloadLink.safeFileName(".."))
    }
}
