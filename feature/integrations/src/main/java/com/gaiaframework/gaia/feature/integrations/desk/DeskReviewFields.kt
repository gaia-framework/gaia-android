package com.gaiaframework.gaia.feature.integrations.desk

import com.gaiaframework.gaia.core.model.desk.DeskInput
import com.gaiaframework.gaia.feature.integrations.R

internal val DeskInput.isPreparedEmail get() = kind == "draft" || kind == "send"

private val DeskInput.messageLabel get() = if (isPreparedEmail) R.string.desk_body else R.string.desk_text

internal fun DeskInput.fields() =
    buildList {
        addAll(contactFields())
        to?.forEach { add(R.string.desk_to to it) }
        cc?.forEach { add(R.string.desk_cc to it) }
        bcc?.forEach { add(R.string.desk_bcc to it) }
        add((if (isPreparedEmail) R.string.desk_subject else R.string.desk_title) to title)
        body?.let { add(messageLabel to it) }
        addAll(resourceFields())
    }

private fun DeskInput.contactFields() =
    buildList {
        email?.let { add(R.string.desk_email to it) }
        otherEmails?.forEach { add(R.string.desk_other_emails to it) }
        relationship?.let { add(R.string.desk_relationship to it) }
        importantDate?.let { add(R.string.desk_important_date to it) }
        phone?.let { add(R.string.desk_phone to it) }
        alias?.let { add(R.string.desk_alias to it) }
    }

private fun DeskInput.documentFields() =
    buildList {
        sourceDocumentId?.let { add(R.string.desk_source_copy to it) }
        replySubject?.let { add(R.string.desk_reply_subject to it) }
        replyBody?.let { add(R.string.desk_reply_body to it) }
    }

private fun DeskInput.recipientFields() =
    recipientSources.orEmpty().map { source ->
        val values = listOfNotNull(source.email, source.provider, source.providerAccountId, source.id, source.version)
        R.string.desk_recipient_source to values.joinToString("\n")
    }

private fun DeskInput.resourceFields() =
    buildList {
        addAll(documentFields())
        format?.let { add(R.string.desk_format to it) }
        action?.let { add(R.string.desk_action to it) }
    }

internal fun DeskInput.references() =
    buildList {
        providerAccountId?.let { add(R.string.desk_account_id to it) }
        attachmentId?.let { add(R.string.desk_attachment to it) }
        resourceId?.let { add(R.string.desk_resource to it) }
        version?.let { add(R.string.desk_version to it) }
        destinationId?.let { add(R.string.desk_destination to it) }
        ids?.forEach { add(R.string.desk_ids to it) }
        addAll(recipientFields())
    }
