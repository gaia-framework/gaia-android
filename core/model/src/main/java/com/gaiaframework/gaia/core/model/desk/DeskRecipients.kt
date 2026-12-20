package com.gaiaframework.gaia.core.model.desk

internal fun DeskInput.validRecipients(): Boolean {
    val sources = recipientSources ?: return true
    if (kind !in setOf("send", "draft") || sources.isEmpty()) return false
    val audience = to.orEmpty()
    return sources.all { it.validSource() && it.email in audience }
}

private fun DeskRecipient.validSource(): Boolean {
    if (email.isBlank() || id.isBlank() || version.isBlank()) return false
    return when (provider) {
        "local" -> providerAccountId == null && isDeskId(id)
        "google", "microsoft" -> !providerAccountId.isNullOrBlank()
        else -> false
    }
}
