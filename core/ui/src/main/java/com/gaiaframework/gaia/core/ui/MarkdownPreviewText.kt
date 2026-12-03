package com.gaiaframework.gaia.core.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.style.TextOverflow
import com.gaiaframework.gaia.core.common.MarkdownPreview

@Composable
fun MarkdownPreviewText(
    content: String,
    onOverflow: (Boolean) -> Unit,
) {
    Text(
        remember(content) { MarkdownPreview.text(content) },
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { onOverflow(it.hasVisualOverflow) },
    )
}
