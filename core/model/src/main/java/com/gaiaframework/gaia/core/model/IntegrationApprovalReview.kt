package com.gaiaframework.gaia.core.model

import com.gaiaframework.gaia.core.model.desk.DeskTrackingApproval
import com.gaiaframework.gaia.core.model.desk.deskPreparationTools
import com.gaiaframework.gaia.core.model.desk.deskTrackingApproval
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

private const val MAIL_PREVIEW_ERROR =
    "The complete frozen email preview is missing or invalid. Reject this request and ask for a new preview before sending."
private const val ENVELOPE_PREVIEW_ERROR =
    "The approval request is missing or malformed. Reject this request and ask for a complete frozen preview."
private val FROZEN_DIGEST = Regex("[a-f0-9]{64}")

internal val PendingRunApproval.gatedCallsForReview: List<JsonObject>
    get() =
        reviewCalls(payload).orEmpty()

val PendingRunApproval.envelopePreviewErrors: List<String>
    get() = if (reviewCalls(payload) == null) listOf(ENVELOPE_PREVIEW_ERROR) else emptyList()

private fun reviewCalls(value: JsonElement?): List<JsonObject>? {
    val calls = reviewCallValues(value) ?: return null
    if (calls.isEmpty() || !calls.all(::validReviewCall)) return null
    return calls.map { it as JsonObject }
}

private fun reviewCallValues(value: JsonElement?): List<JsonElement>? =
    when (value) {
        is JsonArray -> value
        is JsonObject ->
            when {
                value.containsKey("gatedToolCalls") && value.containsKey("toolName") -> null
                value.containsKey("gatedToolCalls") -> value["gatedToolCalls"] as? JsonArray
                else -> listOf(value)
            }
        else -> null
    }

private fun validReviewCall(value: JsonElement): Boolean {
    val call = value as? JsonObject ?: return false
    val name = call.text("toolName") ?: return false
    // A Desk decision is accepted only through a fresh, authenticated review.
    if (name in deskPreparationTools || call.containsKey("reviewId") || call.containsKey("deskReviewId")) return false
    return !call.containsKey("gatedToolCalls") && name.isNotBlank() && name == name.trim()
}

val PendingRunApproval.mailPreviewErrors: List<String>
    get() =
        gatedCallsForReview.mapNotNull { call ->
            if (call.deskTrackingApproval() == DeskTrackingApproval.Incomplete) {
                "The mail tracking preview is incomplete. Request a fresh review before continuing."
            } else {
                mailApprovalPreviewError(call.text("toolName").orEmpty(), call["requestedPayloadPreview"])
            }
        }

val PendingRunApproval.approvalPreviewErrors: List<String>
    get() = envelopePreviewErrors + calendarReviews.mapNotNull { it.error } + mailPreviewErrors

fun mailApprovalPreviewError(
    toolName: String,
    preview: JsonElement?,
): String? {
    if (toolName !in setOf("gmail_send", "outlook_send")) return null
    val value = preview as? JsonObject ?: return MAIL_PREVIEW_ERROR
    val complete = completeSender(value) && value.text("digest")?.matches(FROZEN_DIGEST) == true && completeMailContent(value)
    return if (complete) null else MAIL_PREVIEW_ERROR
}

private fun completeSender(value: JsonObject): Boolean {
    val sender = value["senderAccount"] as? JsonObject ?: return false
    val account = value.text("providerAccountId") ?: return false
    return account.isNotBlank() && sender.text("providerAccountId") == account && sender.text("email")?.isNotBlank() == true
}

private fun completeMailContent(value: JsonObject): Boolean =
    value.text("subject") != null &&
        value.text("body") != null &&
        addresses(value["to"], required = true) &&
        addresses(value["cc"]) &&
        addresses(value["bcc"]) &&
        (value["attachments"] as? JsonArray)?.all(::completeMailAttachment) == true

private fun addresses(
    value: JsonElement?,
    required: Boolean = false,
): Boolean {
    val items = value as? JsonArray ?: return false
    return (!required || items.isNotEmpty()) &&
        items.all { item ->
            (item as? JsonPrimitive)?.let { it.isString && it.content.isNotBlank() } == true
        }
}

private fun completeMailAttachment(value: JsonElement): Boolean {
    val attachment = value as? JsonObject ?: return false
    val size = attachment["size"] as? JsonPrimitive ?: return false
    return listOf("downloadId", "name", "mimeType", "sha256").all { attachment.text(it)?.isNotBlank() == true } &&
        !size.isString &&
        size.longOrNull?.let { it >= 0 } == true
}

private fun JsonObject.text(name: String): String? = (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content
