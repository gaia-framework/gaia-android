package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.common.MarkdownPreview
import com.gaiaframework.gaia.core.model.ConversationMessage
import com.gaiaframework.gaia.core.model.Subagent
import com.gaiaframework.gaia.core.model.normalizeSubagentName

internal fun fullSubagentAssignment(
    preview: String?,
    messages: List<ConversationMessage>,
    assignment: String? = null,
): String? =
    assignment ?: messages
        .firstOrNull { it.role == "user" }
        ?.content
        ?.filter { it.type == "text" }
        ?.mapNotNull { it.text?.takeIf(String::isNotBlank) }
        ?.joinToString("\n\n")
        ?.takeIf(String::isNotBlank) ?: preview

internal fun subagentTaskTitle(
    task: String?,
    fallback: String,
): String {
    val normalized = task.orEmpty().trim().replace(WHITESPACE, " ")
    if (normalized.isEmpty()) return fallback
    val sentence = normalized.split(SENTENCE_BREAK, limit = 2).first()
    return if (sentence.length > TITLE_LENGTH) sentence.take(TITLE_LENGTH).trimEnd() + "…" else sentence
}

internal fun plainSubagentPreview(markdown: String): String = MarkdownPreview.text(markdown.take(2048)).replace(WHITESPACE, " ").take(240)

internal fun subagentDisplayName(
    worker: Subagent,
    fallback: String,
): String = worker.name?.let(::normalizeSubagentName)?.takeIf(String::isNotEmpty) ?: subagentTaskTitle(worker.task, fallback)

internal fun subagentTaskSubtitle(
    worker: Subagent,
    fallback: String,
): String? =
    worker.task
        ?.takeIf(String::isNotBlank)
        ?.let { subagentTaskTitle(it, fallback) }
        ?.takeUnless { it == subagentDisplayName(worker, fallback) }

@Composable
internal fun SubagentSummaryContent(
    worker: Subagent,
    fallback: String,
) {
    Text(
        subagentDisplayName(worker, fallback),
        style = MaterialTheme.typography.titleSmall,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    subagentTaskSubtitle(worker, fallback)?.let {
        Text(
            it,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(workerStatus(worker), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        worker.model?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        elapsedLabel(worker).removePrefix(" - ").takeIf(String::isNotBlank)?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (worker.state == "open") {
        Text(
            if (worker.currentRunId == null && workerStatus(worker) != "Queued") {
                "Retained in this conversation and available for another assignment."
            } else {
                "Reusable in this conversation after the current assignment."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    worker.latestUpdate?.takeIf(String::isNotBlank)?.let {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "Latest activity",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(plainSubagentPreview(it), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

private const val TITLE_LENGTH = 104
private val WHITESPACE = Regex("\\s+")
private val SENTENCE_BREAK = Regex("(?<=[.!?])\\s+")
