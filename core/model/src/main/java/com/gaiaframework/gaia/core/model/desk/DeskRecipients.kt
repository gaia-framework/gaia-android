package com.gaiaframework.gaia.core.model.desk

internal fun DeskInput.validRecipients(): Boolean {
    val sources = recipientSources ?: return true
    if (kind == "contact") return validAlias(sources.singleOrNull())
    if (kind !in setOf("send", "draft") || sources.isEmpty()) return false
    val audience = to.orEmpty()
    return sources.all { it.validSource() && it.email in audience }
}

private fun DeskInput.validAlias(source: DeskRecipient?): Boolean =
    provider == "local" &&
        !alias.isNullOrBlank() &&
        source != null &&
        source.provider != "local" &&
        source.validSource() &&
        source.email == email

private fun DeskRecipient.validSource(): Boolean {
    if (email.isBlank() || id.isBlank() || version.isBlank()) return false
    return when (provider) {
        "local" -> providerAccountId == null && isDeskId(id)
        "google", "microsoft" -> !providerAccountId.isNullOrBlank()
        else -> false
    }
}
