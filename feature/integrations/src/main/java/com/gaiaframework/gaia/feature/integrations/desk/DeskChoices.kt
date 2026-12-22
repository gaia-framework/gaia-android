package com.gaiaframework.gaia.feature.integrations.desk

import com.gaiaframework.gaia.core.model.desk.DeskEntry
import com.gaiaframework.gaia.core.model.desk.DeskHome
import com.gaiaframework.gaia.core.model.desk.DeskInput
import com.gaiaframework.gaia.core.model.desk.DeskItem
import com.gaiaframework.gaia.core.model.desk.DeskRecipient
import com.gaiaframework.gaia.core.model.desk.downloadable

internal fun DeskHome.privateContact(
    id: String,
    version: String?,
): DeskInput? =
    items
        .singleOrNull {
            it.id == id &&
                it.digest == version &&
                it.status == "completed" &&
                it.input.kind == "contact" &&
                it.input.provider == "local" &&
                it.input.resourceId == null
        }?.input

internal fun List<DeskAccount>.canReadSources(
    input: DeskInput,
    home: DeskHome,
): Boolean =
    input.recipientSources.orEmpty().all { source ->
        if (source.provider != "local") return@all canReadContact(source)
        val contact = home.privateContact(source.id, source.version) ?: return@all false
        if (source.email != contact.email && source.email !in contact.otherEmails.orEmpty()) return@all false
        // A private nickname can still depend on a particular connected address book.
        contact.recipientSources.orEmpty().all { linked ->
            linked.provider != "local" && linked.email == source.email && canReadContact(linked)
        }
    }

private fun List<DeskAccount>.canReadContact(source: DeskRecipient) =
    any { it.provider == source.provider && it.id == source.providerAccountId && it.canReadContacts }

internal fun DeskEntry.addressOptions(): List<DeskEntry> =
    (listOfNotNull(email) + otherEmails.orEmpty())
        .filter { it.isNotBlank() }
        .distinctBy { it.lowercase() }
        .map { address ->
            // Provider detail can repeat the primary address even when choosing a different one.
            copy(
                title = if (title == email) address else title,
                detail = listOfNotNull(alias, relationship, phone).joinToString(" · "),
                email = address,
                otherEmails = null,
            )
        }

internal fun DeskInput.linkContact(
    entry: DeskEntry,
    account: DeskAccount,
): DeskInput {
    val address = entry.email ?: return this
    val source = DeskRecipient(account.provider, account.id, entry.id, entry.version ?: return this, address)
    if (kind != "contact" || provider != "local" || account.provider == "local") return this
    return copy(
        title = title.ifBlank { entry.title },
        email = address,
        otherEmails = null,
        recipientSources = listOf(source),
    )
}

internal fun Map<String, String>.updateMail(
    input: DeskInput,
    entry: DeskEntry,
): Map<String, String> =
    if (entry.id in input.ids.orEmpty() && entry.mailState != null) {
        this + (entry.id to entry.mailState.orEmpty())
    } else {
        this - entry.id
    }

internal fun DeskInput.mailBlocked(mailState: String?) =
    when {
        kind != "organize" -> false
        mailState == "draft" -> true
        else -> mailState != null && action == mailState
    }

internal val DeskEditor.blockedMessages: List<String>
    get() = input.ids.orEmpty().filter { input.mailBlocked(selectedMail[it]) }

internal val DeskInput.cloudCopy get() = sourceDocumentId != null && provider != "local"

internal val DeskInput.linkedNickname get() = kind == "contact" && !recipientSources.isNullOrEmpty()

internal fun DeskItem.documentCopy(cloud: Boolean): DeskInput {
    require(downloadable)
    return input.copy(
        provider = if (cloud) "" else "local",
        sourceDocumentId = id,
        replySubject = null,
        replyBody = null,
    )
}

internal fun DeskItem.attachmentDraft(): DeskInput {
    require(downloadable)
    return DeskInput(
        kind = "draft",
        provider = "local",
        title = input.replySubject ?: input.title,
        body = input.replyBody,
        attachmentId = id,
    )
}
