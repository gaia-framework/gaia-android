package com.gaiaframework.gaia.core.model.desk

import com.gaiaframework.gaia.core.model.RunContent
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

private val reviewIdPattern = Regex("(?i)[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")
private val digestPattern = Regex("[a-f0-9]{64}")
private val attachmentFingerprint = Regex("[^\\r\\n]+ · [0-9]+ bytes · SHA-256 [a-f0-9]{64}")
private val supportedKinds =
    setOf(
        "contact",
        "draft",
        "send",
        "organize",
        "document",
        "folder",
        "rename",
        "copy",
        "move",
        "edit",
        "compare",
        "summary",
    )
private val supportedFormats = setOf("docx", "text", "markdown", "googleDoc")
private val supportedActions = setOf("archive", "read", "unread", "label", "unlabel", "move")

fun isDeskId(id: String): Boolean = reviewIdPattern.matches(id)

fun RunContent.deskReviewId(): String? {
    if (type != "tool_invocation" || status != "completed" || functionName != "prepare_desk_item") return null
    val value = (displayResult as? JsonObject)?.get("value") as? JsonObject ?: return null
    if (value["status"] != JsonPrimitive("pending")) return null
    return (value["reviewId"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(::isDeskId)
}

fun DeskItem.hasValidIdentity() = isDeskId(id) && revision > 0 && digestPattern.matches(digest)

fun DeskItem.canApprove(now: Instant): Boolean {
    if (!hasValidIdentity() || status != "pending" || details.none { it.isNotBlank() }) return false
    if ((input.attachmentId != null || input.sourceDocumentId != null) && !hasAttachmentEvidence()) return false
    val validUntil = runCatching { Instant.parse(expiresAt) }.getOrNull() ?: return false
    return validUntil.isAfter(now) && input.validReview()
}

// The preview lists private scope, selected contacts and then file evidence, before any provider-supplied text.
private fun DeskItem.hasAttachmentEvidence(): Boolean {
    var index = 0
    if (input.provider == "local" && details.getOrNull(index++) != "Private to your GAIA account") return false
    if (!input.recipientSources.isNullOrEmpty()) {
        val contacts = input.recipientSources.joinToString(", ") { "${it.email} (${it.provider})" }
        if (details.getOrNull(index++) != "Selected contacts · $contacts") return false
    }
    return details.getOrNull(index)?.matches(attachmentFingerprint) == true
}

val DeskItem.downloadable: Boolean
    get() =
        status == "completed" &&
            input.kind == "document" &&
            input.provider == "local" &&
            (input.format == null || input.format in setOf("docx", "text", "markdown"))

fun DeskInput.validReview(): Boolean =
    kind in supportedKinds &&
        title.isNotBlank() &&
        validProvider() &&
        validParameters() &&
        validExtensions() &&
        validIdentifiers() &&
        validSelection() &&
        validRecipients() &&
        validPayload()

private fun DeskInput.validParameters() = (format == null || format in supportedFormats) && (action == null || action in supportedActions)

private fun DeskInput.validProvider(): Boolean =
    when (provider) {
        "google", "microsoft" -> !providerAccountId.isNullOrBlank()
        "local" -> providerAccountId == null && kind in setOf("contact", "draft", "document", "compare")
        else -> false
    }

private fun DeskInput.validIdentifiers(): Boolean {
    if (resourceId == null && version != null) return false
    if (resourceId != null && (resourceId.isBlank() || version.isNullOrBlank())) return false
    if (attachmentId != null && !isDeskId(attachmentId)) return false
    return provider != "local" || validLocalSource()
}

private fun DeskInput.validLocalSource(): Boolean = destinationId == null && (kind == "contact" || resourceId == null)

private fun DeskInput.validSelection(): Boolean =
    when (kind) {
        "edit", "copy", "rename", "move" -> resourceId != null
        "compare" -> comparable()
        "organize", "summary" -> validIds()
        else -> true
    }

private fun DeskInput.comparable() =
    validIds() &&
        ids?.size == 2 &&
        (provider == "google" || (provider == "local" && ids.all(::isDeskId)))

private fun DeskInput.validIds() = !ids.isNullOrEmpty() && ids.size <= 10 && ids.none { it.isBlank() } && ids.distinct().size == ids.size

private fun DeskInput.validPayload(): Boolean =
    when (kind) {
        "send" -> validMessage()
        "document", "edit" -> validDocument()
        "organize" -> validMailChange()
        "move", "copy" -> !destinationId.isNullOrBlank()
        "contact" -> !email.isNullOrBlank() || !phone.isNullOrBlank()
        else -> true
    }

private fun DeskInput.validMessage() = !to.isNullOrEmpty() && to.none { it.isBlank() } && !body.isNullOrBlank()

private fun DeskInput.validDocument(): Boolean {
    if (body.isNullOrBlank()) return false
    return when {
        kind == "edit" -> provider == "google"
        format == "googleDoc" -> provider == "google"
        else -> format == null || format in supportedFormats
    }
}

private fun DeskInput.validMailChange(): Boolean =
    when (action) {
        "move" -> provider == "microsoft" && !destinationId.isNullOrBlank()
        "label", "unlabel" -> provider == "google" && !destinationId.isNullOrBlank()
        else -> action in supportedActions && destinationId == null
    }
