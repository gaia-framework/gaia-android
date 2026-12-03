package com.gaiaframework.gaia.core.ui

import com.gaiaframework.gaia.core.model.MediaExport
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class PrivateFileSaveTest {
    private val export = MediaExport("content://private/file", "fixture.txt", "text/plain")

    @Test fun `document results claim the exact owner once and never survive cancellation or recreation`() {
        val requests = PrivateFileSaveRequests()
        requests.prepare(1, export)
        assertNull(requests.take(2))
        assertNull(requests.take(1))
        requests.prepare(1, export)
        assertEquals(export, requests.take(1)?.export)
        assertNull(requests.take(1))
        requests.prepare(1, export)
        requests.clear()
        assertNull(requests.take(1))
        assertNull(PrivateFileSaveRequests().take(1))
    }

    @Test fun `sign out drops a pending document result even after signing in again`() {
        val requests = PrivateFileSaveRequests()
        requests.prepare(1, export)
        assertNull(requests.take(null))
        assertNull(requests.take(1))
    }

    @Test fun `a cancelled copy cannot complete or clear a later save for the same owner`() {
        val requests = PrivateFileSaveRequests()
        val first = requests.startCopy()
        assertTrue(requests.isCurrentCopy(first))
        requests.clear()
        val next = requests.startCopy()
        assertTrue(requests.isCurrentCopy(next))
        assertEquals(false, requests.isCurrentCopy(first))
    }

    @Test fun `bounded save preserves exact bytes and refuses excess before writing them`() {
        val bytes = ByteArray(70) { it.toByte() }
        val output = ByteArrayOutputStream()
        assertEquals(70L, copyPrivateFile(ByteArrayInputStream(bytes), output, 70) { true })
        assertArrayEquals(bytes, output.toByteArray())
        val tooSmall = ByteArrayOutputStream()
        assertTrue(runCatching { copyPrivateFile(ByteArrayInputStream(bytes), tooSmall, 69) { true } }.isFailure)
        assertEquals(0, tooSmall.size())
    }

    @Test fun `owner change while reading prevents the old bytes reaching the destination`() {
        var active = true
        val input =
            object : ByteArrayInputStream(byteArrayOf(1, 2, 3)) {
                override fun read(
                    buffer: ByteArray,
                    offset: Int,
                    length: Int,
                ): Int {
                    val count = super.read(buffer, offset, length)
                    active = false
                    return count
                }
            }
        val output = ByteArrayOutputStream()
        val failure = runCatching { copyPrivateFile(input, output, 10) { active } }.exceptionOrNull()
        assertTrue(failure is CancellationException)
        assertEquals(0, output.size())
    }

    @Test fun `cancelled saves do not read or write another chunk`() {
        val output = ByteArrayOutputStream()
        val failure = runCatching { copyPrivateFile(ByteArrayInputStream(byteArrayOf(1)), output, 10) { false } }.exceptionOrNull()
        assertTrue(failure is CancellationException)
        assertEquals(0, output.size())
    }
}
