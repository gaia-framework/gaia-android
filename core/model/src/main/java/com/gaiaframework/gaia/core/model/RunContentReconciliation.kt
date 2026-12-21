package com.gaiaframework.gaia.core.model

import kotlinx.serialization.json.JsonNull

object RunContentReconciliation {
    fun identity(item: RunContent): String? =
        when {
            item.type == "image" && !item.mediaId.isNullOrBlank() -> "image:${item.mediaId}"
            item.type == "tool_invocation" && !item.toolInvocationId.isNullOrBlank() -> "tool:${item.toolInvocationId}"
            !item.contentItemId.isNullOrBlank() -> "${item.type}:${item.contentItemId}"
            else -> null
        }

    fun upsert(
        content: List<RunContent>,
        item: RunContent,
    ): List<RunContent> {
        val key = identity(item) ?: return content + item
        val exact = content.indexOfFirst { it.type == item.type && identity(it) == key }
        val index = if (exact >= 0) exact else aliasIndex(content, item)

        if (index < 0) return content + item
        return content.toMutableList().apply { set(index, merge(content[index], item)) }
    }

    private fun aliasIndex(
        content: List<RunContent>,
        item: RunContent,
    ): Int {
        if (item.contentItemId.isNullOrBlank()) return -1

        val aliases = content.withIndex().filter { it.value.type == item.type && it.value.contentItemId == item.contentItemId }
        val owners = (aliases.mapNotNull { canonicalId(it.value) } + listOfNotNull(canonicalId(item))).distinct()

        if (owners.size > 1) return -1
        return aliases.firstOrNull { canAlias(it.value, item) }?.index ?: -1
    }

    private fun canonicalId(item: RunContent): String? =
        when (item.type) {
            "image" -> item.mediaId
            "tool_invocation" -> item.toolInvocationId
            else -> null
        }?.takeIf(String::isNotBlank)

    private fun canAlias(
        existing: RunContent,
        incoming: RunContent,
    ): Boolean = canonicalId(existing) == null || canonicalId(incoming) == null

    fun merge(
        existing: RunContent,
        incoming: RunContent,
    ): RunContent {
        if (existing.type == "image" && incoming.type == "image") {
            return mergeImage(existing, incoming)
        }

        if (existing.type != "tool_invocation") return incoming
        if (isStale(existing.status, incoming.status)) return existing
        return mergePayload(existing, incoming)
    }

    private fun mergeImage(
        existing: RunContent,
        incoming: RunContent,
    ): RunContent =
        incoming.copy(
            contentItemId = existing.contentItemId?.takeIf(String::isNotBlank) ?: incoming.contentItemId,
            mediaId = incoming.mediaId?.takeIf(String::isNotBlank) ?: existing.mediaId,
            url = incoming.url ?: existing.url,
            fileName = incoming.fileName ?: existing.fileName,
            mimeType = incoming.mimeType ?: existing.mimeType,
            fileSize = incoming.fileSize ?: existing.fileSize,
            urlExpiresAt = incoming.urlExpiresAt ?: existing.urlExpiresAt,
            editMaskMediaId = incoming.editMaskMediaId ?: existing.editMaskMediaId,
        )

    private fun isStale(
        existing: String?,
        incoming: String?,
    ): Boolean {
        if (incoming == null) return false
        if (existing in terminalStatuses) return incoming != existing
        if (existing in setOf("approved", "executing", "running") && incoming in setOf("rejected", "denied")) return true
        return (existing in setOf("executing", "running") && incoming == "cancelled") || rank(incoming) < rank(existing)
    }

    private fun mergePayload(
        existing: RunContent,
        incoming: RunContent,
    ): RunContent =
        existing.copy(
            contentItemId = existing.contentItemId?.takeIf(String::isNotBlank) ?: incoming.contentItemId,
            toolInvocationId = existing.toolInvocationId?.takeIf(String::isNotBlank) ?: incoming.toolInvocationId,
            toolId = incoming.toolId ?: existing.toolId,
            functionName = incoming.functionName ?: existing.functionName,
            status = incoming.status ?: existing.status,
            displayArguments = incoming.displayArguments?.takeUnless { it is JsonNull } ?: existing.displayArguments,
            displayResult = mergeResult(existing, incoming),
            pendingApproval = mergeApproval(existing, incoming),
        )

    private fun mergeResult(
        existing: RunContent,
        incoming: RunContent,
    ) = when {
        // Never promote streamed partial content into a completed presentation.
        (incoming.functionName ?: existing.functionName) == PresentationTool.FUNCTION ->
            when {
                incoming.status == "completed" -> incoming.displayResult
                PresentationTool.completed(existing) -> existing.displayResult
                else -> null
            }
        else -> incoming.displayResult?.takeUnless { it is JsonNull } ?: existing.displayResult
    }

    private fun mergeApproval(
        existing: RunContent,
        incoming: RunContent,
    ) = if ((incoming.status ?: existing.status) == "requires_approval") {
        incoming.pendingApproval ?: existing.pendingApproval
    } else {
        null
    }

    private fun rank(status: String?): Int =
        when (status) {
            "started" -> 1
            "requires_approval" -> 2
            "approved" -> 3
            "executing", "running" -> 4
            in terminalStatuses -> 5
            else -> 0
        }

    private val terminalStatuses = setOf("completed", "failed", "rejected", "denied", "cancelled")
}
