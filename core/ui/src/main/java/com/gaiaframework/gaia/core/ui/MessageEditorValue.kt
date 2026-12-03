package com.gaiaframework.gaia.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** The host owns draft text. Saved UI state contains only selection offsets, never a second draft. */
@Composable
internal fun rememberMessageEditorValue(text: String): MessageEditorValue {
    val selection = rememberSaveable(stateSaver = MessageSelectionSaver) { mutableStateOf(TextRange(text.length)) }
    return remember { MessageEditorValue(text, selection) }
}

/** Save offsets at the same time as each edit; a later effect can miss the last selection before recreation. */
@Stable
internal class MessageEditorValue(
    text: String,
    private val savedSelection: MutableState<TextRange>,
) {
    private var current by mutableStateOf(TextFieldValue(text, savedSelection.value))

    var value: TextFieldValue
        get() = current
        set(value) {
            current = value
            savedSelection.value = value.selection
        }
}

private val MessageSelectionSaver =
    listSaver<TextRange, Int>(
        save = { listOf(it.start, it.end) },
        restore = { TextRange(it[0], it[1]) },
    )
