package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.ConversationSource
import com.gaiaframework.gaia.core.model.SourcePreview
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun ConversationSources(
    sources: List<ConversationSource>,
    onPreview: (ConversationSource) -> Unit,
) {
    var expanded by remember(sources) { mutableStateOf(false) }
    val counts = remember(sources) { sources.groupingBy { it.title.lowercase() }.eachCount() }
    Column {
        sources.take(if (expanded) sources.size else 1).forEachIndexed { index, source ->
            TextButton(onClick = { onPreview(source) }) {
                Icon(Icons.Outlined.Forum, null, Modifier.padding(end = 8.dp))
                val sameTitle = counts.getValue(source.title.lowercase()) > 1
                val time = source.timestamp.conversationSourceDate(sameTitle)
                val label = stringResource(R.string.gaia_source_from, source.title)
                val title = listOfNotNull(label, time).joinToString(" · ")
                val text = if (sameTitle) stringResource(R.string.gaia_source_number, index + 1, sources.size, title) else title
                Text(text, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        if (sources.size > 1) {
            TextButton(onClick = { expanded = !expanded }) {
                Text(
                    if (expanded) {
                        stringResource(
                            R.string.gaia_source_less,
                        )
                    } else {
                        stringResource(R.string.gaia_source_more, sources.size - 1)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourcePreviewSheet(
    preview: SourcePreview,
    onDismiss: () -> Unit,
    onOpen: (() -> Unit)? = null,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val message = preview.message
                when {
                    preview.loading -> CircularProgressIndicator()
                    message == null -> Text(stringResource(R.string.gaia_source_unavailable))
                    else -> {
                        Text(preview.source.title, style = MaterialTheme.typography.titleLarge)
                        val role = if (message.role == "user") R.string.gaia_source_user else R.string.gaia_source_assistant
                        val author = stringResource(role)
                        val byline = listOfNotNull(author, message.timestamp.conversationSourceDate(true)).joinToString(" · ")
                        Text(byline, style = MaterialTheme.typography.labelLarge)
                        val text =
                            message.content
                                .filter { it.type == "text" }
                                .mapNotNull { it.text }
                                .joinToString("\n")
                        Text(text.ifBlank { stringResource(R.string.gaia_source_attachment) })
                    }
                }
            }
            FlowRow(Modifier.padding(top = 12.dp)) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_source_return)) }
                if (preview.message != null && onOpen != null) {
                    TextButton(onClick = onOpen) { Text(stringResource(R.string.gaia_source_open)) }
                }
            }
        }
    }
}

internal fun String?.conversationSourceDate(includeTime: Boolean): String? {
    if (this == null) return null
    val instant = runCatching { Instant.parse(this) }.getOrNull() ?: return null
    // Older servers sometimes serialized a null reply timestamp as the epoch.
    if (instant == Instant.EPOCH) return null
    val format =
        if (includeTime) {
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT)
        } else {
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        }
    return runCatching { instant.atZone(ZoneId.systemDefault()).format(format) }.getOrNull()
}
