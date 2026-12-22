package com.gaiaframework.gaia.feature.integrations.desk

import android.content.ContentUris
import android.database.MatrixCursor
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CancellationException

class DeviceEmailPickerTest {
    private val selected = ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, 17)
    private val address = "selected@example.test"

    @Test
    fun pickerReadsOnlyTheSelectedEmailAndClosesTheCursor() {
        for (source in listOf(selected, ContentUris.withAppendedId(Email.CONTENT_URI, 17))) {
            lateinit var cursor: MatrixCursor
            val actual =
                selectedDeviceEmail(source) { uri, projection ->
                    assertEquals(source, uri)
                    assertEquals(listOf(Email.ADDRESS, ContactsContract.Data.MIMETYPE), projection.toList())
                    cursor = MatrixCursor(projection)
                    cursor.addRow(arrayOf(address, Email.CONTENT_ITEM_TYPE))
                    cursor
                }
            assertEquals(address, actual)
            assertTrue(cursor.isClosed)
        }
    }

    @Test
    fun pickerRejectsOtherProvidersCollectionsAndAmbiguousSelections() {
        val other = Uri.parse("content://example.test/data/17")
        val untrusted = selected.buildUpon().appendQueryParameter("directory", "2").build()
        for (uri in listOf(null, Email.CONTENT_URI, ContactsContract.Data.CONTENT_URI, other, untrusted)) {
            assertNull(selectedDeviceEmail(uri) { _, _ -> throw AssertionError("Unexpected read") })
        }
        assertNull(selectedDeviceEmail(selected) { _, _ -> throw SecurityException("Permission expired") })
        assertNull(selectedDeviceEmail(selected) { _, _ -> null })
        assertNull(read(emptyList()))
        assertNull(read(listOf(address, "extra@example.test")))
        assertNull(read(listOf("person@company")))
        assertNull(read(listOf("a..b@example.com")))
        assertEquals("o'connor+test@example.com", read(listOf("o'connor+test@example.com")))
        assertNull(read(listOf(address), ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE))
        assertNull(read(listOf("$address\nBcc: extra@example.test")))
    }

    @Test(expected = CancellationException::class)
    fun cancellingThePickerDoesNotReportAnInvalidAddress() {
        selectedDeviceEmail(selected) { _, _ -> throw CancellationException() }
    }

    private fun read(
        rows: List<String>,
        type: String = Email.CONTENT_ITEM_TYPE,
    ) = selectedDeviceEmail(selected) { _, projection ->
        MatrixCursor(projection).apply {
            rows.forEach { addRow(arrayOf(it, type)) }
        }
    }
}
