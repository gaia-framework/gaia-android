package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class NativeExternalReturnTest {
    @Test
    fun `callback transaction correlation is memory only in serializable navigation values`() {
        val callback =
            NativeExternalReturn(
                1,
                NativeExternalFlow.INTEGRATION,
                "google",
                NativeExternalStatus.SUCCESS,
                integrationTxnId = "private-transaction",
            )
        val saved = Json.encodeToString(NativeExternalReturn.serializer(), callback)
        assertFalse(saved.contains("private-transaction"))
        assertFalse(saved.contains("integrationTxnId"))
        val restored = Json.decodeFromString(NativeExternalReturn.serializer(), saved)
        assertNull(restored.integrationTxnId)
        assertEquals(NativeExternalFlow.INTEGRATION, restored.flow)
        assertEquals("google", restored.provider)
    }
}
