package com.gaiaframework.gaia.core.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageEditorValueTest {
    @Test fun `last selection is immediately available for recreation without a composition effect`() {
        val selection = mutableStateOf(TextRange(6))
        val text = "Edited paragraph.\n\nSecond paragraph."
        val editor = MessageEditorValue(text, selection)
        editor.value = TextFieldValue(text, TextRange(7, 16))
        assertEquals(TextRange(7, 16), selection.value)
        val restored = MessageEditorValue(text, selection)
        assertEquals(editor.value, restored.value)
    }

    @Test fun `host text changes clamp saved offsets without saving a second draft`() {
        val selection = mutableStateOf(TextRange(9, 14))
        val editor = MessageEditorValue("Initial long draft", selection)
        editor.value = editor.value.copy(text = "Short")
        assertEquals(TextRange(5), selection.value)
        assertEquals("Short", MessageEditorValue("Short", selection).value.text)
    }
}
