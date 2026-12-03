package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

/** Parent-written progress is readable inline in the original content order, including after completion. */
@Composable
fun InlineProgressText(
    text: String?,
    label: String? = null,
    onOpenLink: ((String) -> Unit)? = null,
    style: TextStyle = MaterialTheme.typography.bodySmall,
) {
    text?.takeIf(String::isNotBlank)?.let {
        val borderColor = MaterialTheme.colorScheme.outlineVariant
        Column(
            Modifier
                .drawBehind {
                    drawLine(borderColor, Offset(1.dp.toPx(), 0f), Offset(1.dp.toPx(), size.height), 2.dp.toPx())
                }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            label?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
            GaiaMarkdown(it, style = style, onOpenLink = onOpenLink)
        }
    }
}
