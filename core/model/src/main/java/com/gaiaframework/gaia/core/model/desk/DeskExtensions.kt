package com.gaiaframework.gaia.core.model.desk

import java.time.LocalDate

internal fun DeskInput.validExtensions(): Boolean = validContactFields() && validDocumentFields() && validOutlookReply()

private fun DeskInput.validContactFields(): Boolean {
    val privateFields = importantDate != null || relationship != null || alias != null
    if (kind != "contact") return !privateFields && otherEmails == null
    if (privateFields && provider != "local") return false
    return validAdditionalEmails() && (importantDate == null || validDeskDate(importantDate))
}

fun validDeskDate(date: String): Boolean = date.length == 10 && runCatching { LocalDate.parse(date).year > 0 }.getOrDefault(false)

private fun DeskInput.validAdditionalEmails(): Boolean {
    if (otherEmails == null) return true
    val maximum = if (provider == "microsoft") 2 else 9
    if (email.isNullOrBlank() || otherEmails.size !in 1..maximum || recipientSources != null) return false
    val all = otherEmails + email
    return all.none { it.isBlank() } && all.distinctBy { it.trim().lowercase() }.size == all.size
}

private fun DeskInput.validDocumentFields(): Boolean {
    if (sourceDocumentId != null && (kind != "document" || !isDeskId(sourceDocumentId))) return false
    if (replySubject == null && replyBody == null) return true
    return kind == "document" && provider == "local" && !replySubject.isNullOrBlank() && !replyBody.isNullOrBlank()
}

private fun DeskInput.validOutlookReply(): Boolean {
    if (provider != "microsoft" || resourceId == null || kind !in setOf("draft", "send")) return true
    return !to?.singleOrNull().isNullOrBlank() && cc.isNullOrEmpty() && bcc.isNullOrEmpty()
}
