package com.gaiaframework.gaia.core.model.desk

private val localPart = Regex("[A-Za-z0-9_'+.-]*[A-Za-z0-9_+-]")
private val domainLabel = Regex("[A-Za-z0-9][A-Za-z0-9-]*")
private val domainSuffix = Regex("[A-Za-z]{2,}")

/** Match the Desk and mail tracking schemas' bounded z.email() syntax without changing mailbox case. */
fun validDeskEmail(address: String): Boolean {
    if (address.length > 254) return false
    val local = address.substringBefore('@')
    if (!localPart.matches(local) || local.startsWith('.') || ".." in local) return false
    val labels = address.substringAfter('@', "").split('.')
    return labels.size > 1 && domainSuffix.matches(labels.last()) && labels.dropLast(1).all(domainLabel::matches)
}

fun DeskInput.validDeskAddresses(): Boolean =
    (email == null || validDeskEmail(email)) &&
        otherEmails.orEmpty().all(::validDeskEmail) &&
        listOfNotNull(to, cc, bcc).all { it.size <= 25 && it.all(::validDeskEmail) }

internal fun DeskInput.validRecipients(): Boolean = validDeskAddresses() && validSources()

fun DeskInput.includesRecipient(email: String): Boolean = email in to.orEmpty() || email in cc.orEmpty() || email in bcc.orEmpty()

private fun DeskInput.validSources(): Boolean {
    val sources = recipientSources ?: return true
    if (kind == "contact") return validAlias(sources.singleOrNull())
    if (kind !in setOf("send", "draft") || sources.size !in 1..25) return false
    return sources.all { it.validSource() && includesRecipient(it.email) }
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
