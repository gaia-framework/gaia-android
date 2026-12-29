package com.gaiaframework.gaia.feature.integrations.desk

import com.gaiaframework.gaia.core.domain.features.DraftStatus
import com.gaiaframework.gaia.core.model.desk.DeskEntry
import com.gaiaframework.gaia.core.model.desk.DeskHome
import com.gaiaframework.gaia.core.model.desk.DeskInput
import com.gaiaframework.gaia.core.model.desk.DeskItem
import com.gaiaframework.gaia.core.model.desk.DeskRecipient
import com.gaiaframework.gaia.core.model.desk.DeskResults
import com.gaiaframework.gaia.core.model.desk.downloadable
import com.gaiaframework.gaia.core.model.desk.includesRecipient
import com.gaiaframework.gaia.feature.integrations.GoogleIntegrationsState
import com.gaiaframework.gaia.feature.integrations.MicrosoftIntegrationsState

private const val ONEDRIVE_WRITE = "onedrive.write"

internal data class DeskState(
    val open: Boolean = false,
    val home: DeskHome = DeskHome(emptyList(), emptyList()),
    val review: DeskItem? = null,
    val draftStatus: DraftStatus? = null,
    val editor: DeskEditor? = null,
    val followUps: FollowUpState? = null,
    val briefings: DeskBriefings? = null,
    val issue: DeskIssue? = null,
    val busy: Boolean = false,
    val locked: Boolean = false,
)

internal enum class DeskIssue { LOAD, CHANGED, CHECK, SEARCH, SAVE, EXPORT, INVALID, FOLLOW_UP, BRIEFING, DRAFT, PEOPLE, DOCS, DRIVE }

internal fun DeskHome.resolvesAttachment(id: String?) = id == null || items.singleOrNull { it.id == id && it.downloadable } != null

internal data class DeskEditor(
    val input: DeskInput,
    val labels: Map<String, String> = emptyMap(),
    val search: DeskLookup? = null,
    val selectedMail: Map<String, String> = emptyMap(),
) {
    fun changeAccount(account: DeskAccount): DeskEditor {
        if (account.matches(input) || input.linkedNickname) return this
        if (input.kind == "contact" && input.resourceId != null) {
            return DeskEditor(DeskInput("contact", account.provider, "", account.id))
        }
        val providerChanged = input.provider != account.provider
        val connected = account.provider != "local"
        val draft = input.clearSelection().forNewAccount()
        val carryPrivateFields = !connected && draft.kind == "contact"
        return DeskEditor(
            draft.copy(
                provider = account.provider,
                providerAccountId = account.id,
                format = input.format?.takeUnless { providerChanged && it == "googleDoc" } ?: "text".takeIf { input.kind == "document" },
                action = input.action?.takeUnless { providerChanged },
                alias = input.alias?.takeIf { carryPrivateFields },
                relationship = input.relationship?.takeIf { carryPrivateFields },
                importantDate = input.importantDate?.takeIf { carryPrivateFields },
                replySubject = draft.replySubject?.takeUnless { connected },
                replyBody = draft.replyBody?.takeUnless { connected },
            ),
        )
    }

    fun select(
        entry: DeskEntry,
        lookup: Lookup,
        home: DeskHome? = null,
    ): DeskEditor {
        val value = selection(entry, lookup, home)
        val keepOpen = lookup == Lookup.MESSAGES || lookup == Lookup.FILES
        return copy(
            input = value,
            labels = labels + (entry.id to listOf(entry.title, entry.detail).joinToString(" · ")),
            search = search.takeIf { keepOpen },
            selectedMail = if (lookup == Lookup.MESSAGES) selectedMail.updateMail(value, entry) else selectedMail,
        )
    }

    private fun selection(
        entry: DeskEntry,
        lookup: Lookup,
        home: DeskHome?,
    ): DeskInput =
        when (lookup) {
            Lookup.PERSON -> input.addRecipient(entry, search?.account)
            Lookup.ALIAS -> input.linkContact(entry, requireNotNull(search).account)
            Lookup.DESTINATION, Lookup.FOLDER -> input.copy(destinationId = entry.id)
            Lookup.RECORD -> input.editContact(entry, home)
            Lookup.FILE ->
                input.copy(
                    resourceId = entry.id,
                    version = entry.version,
                    title = if (input.usesSourceName) entry.title else input.title,
                )
            Lookup.REPLY -> input.replyTo(entry)
            Lookup.MESSAGES, Lookup.FILES -> input.toggle(entry)
        }

    fun preparedInput(review: DeskItem? = null): DeskInput {
        val sources = input.contactsForRevision(review)
        val selected = sources.orEmpty().associateBy { it.email.mailboxKey() }
        return input
            .copy(
                title = if (input.cloudCopy) input.title else input.title.trim(),
                recipientSources = sources,
                otherEmails = input.otherEmails?.recipients(),
                relationship = input.relationship?.trim()?.ifBlank { null },
                importantDate = input.importantDate?.trim()?.ifBlank { null },
                to = input.to?.selectedAddresses(selected),
                cc = input.cc?.selectedAddresses(selected),
                bcc = input.bcc?.selectedAddresses(selected),
                email = input.email?.trim()?.ifBlank { null },
                alias = input.alias?.trim()?.ifBlank { null },
                phone = input.phone?.trim()?.ifBlank { null },
                destinationId = input.destinationId?.trim()?.ifBlank { null },
            ).withActiveRecipients()
    }
}

private fun DeskInput.editContact(
    entry: DeskEntry,
    home: DeskHome?,
) = copy(
    resourceId = entry.id,
    version = entry.version,
    title = entry.title,
    email = entry.email,
    phone = entry.phone,
    alias = entry.alias,
    otherEmails = entry.otherEmails,
    relationship = entry.relationship,
    importantDate = entry.importantDate,
    recipientSources = home?.privateContact(entry.id, entry.version)?.recipientSources?.takeIf { provider == "local" },
)

// Domain case does not change a mailbox. Preserve the source's exact spelling for server verification.
private fun String.mailboxKey(): String {
    val at = lastIndexOf('@')
    return if (at < 0) this else take(at) + substring(at).lowercase()
}

private fun List<String>.selectedAddresses(selected: Map<String, DeskRecipient>) =
    recipients()?.map { selected[it.mailboxKey()]?.email ?: it }

// The server retains checks when an address reappears in a pending revision.
// Current selections take precedence, and withActiveRecipients removes unused contacts.
private fun DeskInput.contactsForRevision(review: DeskItem?): List<DeskRecipient>? {
    val previous = review?.takeIf { it.status == "pending" }?.input ?: return recipientSources
    if (!isPreparedEmail || !previous.isPreparedEmail) return recipientSources
    val sameSender = previous.provider == "local" || (provider == previous.provider && providerAccountId == previous.providerAccountId)
    val retained = previous.recipientSources.orEmpty().filter { it.provider == "local" || sameSender }
    return (recipientSources.orEmpty() + retained).distinctBy { it.email.mailboxKey() }.ifEmpty { null }
}

private fun DeskInput.forNewAccount(): DeskInput {
    // Choosing the first sender for a private draft must retain the selected contacts and their proofs.
    if (provider == "local") return this
    if (to == null && cc == null && bcc == null) return copy(recipientSources = null)
    val (local, connected) = recipientSources?.partition { it.provider == "local" } ?: return this
    val remote = connected.map { it.email.mailboxKey() }.toSet()
    return copy(
        to = to?.withoutContacts(remote),
        cc = cc?.withoutContacts(remote),
        bcc = bcc?.withoutContacts(remote),
        recipientSources = local.ifEmpty { null },
    )
}

private fun List<String>.withoutContacts(remote: Set<String>) = filterNot { it.trim().mailboxKey() in remote }.ifEmpty { null }

private fun DeskInput.withActiveRecipients(): DeskInput {
    val sources = recipientSources ?: return this
    if (kind == "contact") return this
    return copy(recipientSources = sources.filter { includesRecipient(it.email) }.ifEmpty { null })
}

private fun DeskInput.addRecipient(
    entry: DeskEntry,
    account: DeskAccount?,
): DeskInput {
    val address = entry.email ?: return this
    val version = entry.version ?: return this
    val source = DeskRecipient(account?.provider ?: "local", account?.id, entry.id, version, address)
    val key = address.mailboxKey()
    val others = recipientSources.orEmpty().filterNot { it.email.mailboxKey() == key }
    return addToIfAbsent(address).copy(recipientSources = others + source)
}

// Reselecting a copied contact can update verification, but must never promote a hidden address to To.
internal fun DeskInput.addToIfAbsent(address: String): DeskInput {
    val key = address.mailboxKey()
    val listed = listOfNotNull(to, cc, bcc).flatten().any { it.trim().mailboxKey() == key }
    return if (listed) this else copy(to = to.orEmpty() + address)
}

internal val DeskInput.usesSourceName get() = kind == "move" || kind == "edit"

internal val DeskInput.isReply get() = resourceId != null && (kind == "draft" || kind == "send")

// A thread change resets the audience. Keep contact versions in the editor so preparedInput
// can match the server's verification for any address still used in this revision.
internal fun DeskInput.clearSelection(): DeskInput {
    val cleared = copy(resourceId = null, version = null, ids = null, destinationId = null)
    return when {
        isReply -> cleared.copy(to = null, cc = null, bcc = null)
        usesSourceName -> cleared.copy(title = "")
        else -> cleared
    }
}

private fun DeskInput.replyTo(entry: DeskEntry): DeskInput =
    copy(
        resourceId = entry.id,
        version = entry.version,
        title = entry.title,
        to = listOfNotNull(entry.email),
        cc = null,
        bcc = null,
    )

private fun List<String>.recipients() = map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { null }

private fun DeskInput.toggle(entry: DeskEntry): DeskInput {
    val selected = ids.orEmpty()
    return copy(ids = if (entry.id in selected) selected - entry.id else selected + entry.id)
}

internal enum class Lookup(
    val source: String,
) {
    PERSON("contacts"),
    ALIAS("contacts"),
    RECORD("contacts"),
    REPLY("mail"),
    MESSAGES("mail"),
    FILE("files"),
    FILES("files"),
    FOLDER("files"),
    DESTINATION("destinations"),
}

internal data class DeskLookup(
    val purpose: Lookup,
    val account: DeskAccount,
    val query: String = "",
    val results: DeskResults? = null,
)

internal data class DeskAccount(
    val provider: String,
    val id: String?,
    val label: String,
    val permissions: Set<String> = emptySet(),
) {
    private val mail get() = if (provider == "google") "gmail" else "outlook"
    private val drive get() = if (provider == "google") "drive" else "onedrive"

    fun canSelectFolder(input: DeskInput) =
        input.kind in setOf("document", "folder", "move", "copy") &&
            "$drive.read" in permissions &&
            (provider == "google" || ONEDRIVE_WRITE in permissions)

    val canReadContacts get() = provider == "local" || "contacts.read" in permissions
    val canReply get() = provider != "local" && "$mail.read" in permissions
    val canUpdateContact get() = provider != "microsoft" && canReadContacts

    fun offers(input: DeskInput): Boolean {
        if (!allows(input.kind)) return false
        if (input.linkedNickname) return provider == "local"
        if (input.sourceDocumentId == null) return true
        // Revisions must be saved privately before their exact bytes can be copied to a connected account.
        return if (input.cloudCopy) provider != "local" else provider == "local"
    }

    fun accepts(input: DeskInput): Boolean {
        if (!matches(input) || !offers(input)) return false
        return when (input.kind) {
            "contact" -> input.resourceId == null || canUpdateContact
            "draft", "send" -> input.resourceId == null || canReply
            "folder", "document" -> acceptsFolder(input)
            else -> true
        }
    }

    private fun acceptsFolder(input: DeskInput) = if (input.destinationId != null) canSelectFolder(input) else canCreateHere

    val canCreateHere get() = provider == "local" || "$drive.create" in permissions

    fun matches(input: DeskInput) = provider == input.provider && id == input.providerAccountId

    fun allows(kind: String): Boolean {
        if (provider == "local") return kind in setOf("contact", "draft", "document", "compare")
        return when (kind) {
            "contact" -> "contacts.write" in permissions
            "draft" -> "$mail.drafts" in permissions
            "organize" -> permissions.containsAll(listOf("$mail.organize", "$mail.read"))
            "send" -> "$mail.send" in permissions
            "summary" -> "$mail.read" in permissions
            "document", "folder" -> createsFiles()
            else -> canManageFile(kind)
        }
    }

    private fun createsFiles() =
        "$drive.create" in permissions || (provider == "microsoft" && permissions.containsAll(listOf("onedrive.read", ONEDRIVE_WRITE)))

    private fun canManageFile(kind: String): Boolean {
        if ("$drive.read" !in permissions) return false
        return when (kind) {
            "compare" -> provider == "google"
            "edit" -> provider == "google" && "drive.write" in permissions
            "rename", "move" -> provider == "microsoft" && ONEDRIVE_WRITE in permissions
            "copy" -> "$drive.write" in permissions
            else -> false
        }
    }
}

internal fun deskAccounts(
    google: GoogleIntegrationsState,
    microsoft: MicrosoftIntegrationsState,
) = buildList {
    google.accounts.accounts.filterNot { google.accountsRefreshRequired || it.revocationPending || it.reconnectRequired }.forEach {
        add(
            DeskAccount(
                "google",
                it.providerAccountId,
                "Google · " + (it.email ?: it.providerAccountUsername),
                it.enabledCapabilities.intersect(it.grantedCapabilities.toSet()),
            ),
        )
    }
    microsoft.accounts.accounts.filterNot { microsoft.accountsRefreshRequired || it.revocationPending || it.reconnectRequired }.forEach {
        add(
            DeskAccount(
                "microsoft",
                it.providerAccountId,
                "Microsoft · " + (it.email ?: it.providerAccountUsername),
                it.enabledCapabilities.intersect(it.grantedCapabilities.toSet()),
            ),
        )
    }
}
