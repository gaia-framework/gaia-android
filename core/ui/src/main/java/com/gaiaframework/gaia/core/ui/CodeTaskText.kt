package com.gaiaframework.gaia.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle

// Task summaries can contain file names and code spans. Leave links, commands and unmatched delimiters inert.
private val codeSpan = Regex("(?<![`\\\\])`([^`\\r\\n]+)`(?!`)")

@Composable
fun codeTaskText(text: String): AnnotatedString = remember(text) { formatTaskText(text) }

internal fun formatTaskText(text: String) =
    buildAnnotatedString {
        var cursor = 0
        codeSpan.findAll(text).forEach { span ->
            append(text, cursor, span.range.first)
            withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(span.groupValues[1]) }
            cursor = span.range.last + 1
        }
        append(text, cursor, text.length)
    }
