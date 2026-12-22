package com.gaiaframework.gaia.feature.integrations.desk

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.feature.integrations.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal val deskKinds =
    linkedMapOf(
        "contact" to R.string.desk_contact,
        "draft" to R.string.desk_draft,
        "send" to R.string.desk_send,
        "organize" to R.string.desk_organize,
        "summary" to R.string.desk_summary,
        "document" to R.string.desk_document,
        "folder" to R.string.desk_folder,
        "compare" to R.string.desk_compare,
        "edit" to R.string.desk_edit,
        "rename" to R.string.desk_rename,
        "copy" to R.string.desk_copy,
        "move" to R.string.desk_move,
    )

internal val deskFormats =
    mapOf(
        "text" to R.string.desk_format_plain,
        "markdown" to R.string.desk_format_markdown,
        "docx" to R.string.desk_format_docx,
        "googleDoc" to R.string.desk_format_google,
    )

internal val deskActions =
    mapOf(
        "archive" to R.string.desk_archive,
        "read" to R.string.desk_read,
        "unread" to R.string.desk_unread,
        "label" to R.string.desk_label,
        "unlabel" to R.string.desk_unlabel,
        "move" to R.string.desk_move_mail,
    )

internal val deskIssues =
    mapOf(
        DeskIssue.PEOPLE to R.string.desk_people_disabled,
        DeskIssue.DOCS to R.string.desk_docs_disabled,
        DeskIssue.DRIVE to R.string.desk_drive_license,
        DeskIssue.DRAFT to R.string.desk_draft_unavailable,
        DeskIssue.BRIEFING to R.string.desk_briefing_issue,
        DeskIssue.FOLLOW_UP to R.string.desk_follow_issue,
        DeskIssue.LOAD to R.string.desk_error_load,
        DeskIssue.CHECK to R.string.desk_error_check,
        DeskIssue.SEARCH to R.string.desk_error_search,
        DeskIssue.SAVE to R.string.desk_error_save,
        DeskIssue.EXPORT to R.string.desk_error_export,
        DeskIssue.CHANGED to R.string.desk_error_changed,
        DeskIssue.INVALID to R.string.desk_error_invalid,
    )

internal fun deskStatus(status: String) =
    when (status) {
        "pending" -> R.string.desk_pending
        "completed" -> R.string.desk_completed
        "dispatching" -> R.string.desk_dispatching
        "cancelled" -> R.string.desk_cancelled
        "failed" -> R.string.desk_failed
        else -> R.string.desk_unknown
    }

internal fun deskVerb(kind: String) =
    when (kind) {
        "contact" -> R.string.desk_save_contact
        "draft" -> R.string.desk_save_draft
        "document" -> R.string.desk_save_doc
        "folder" -> R.string.desk_save_folder
        else -> deskKinds.getValue(kind)
    }

internal fun deskTime(value: String): String =
    runCatching {
        DateTimeFormatter
            .ofLocalizedDateTime(FormatStyle.MEDIUM)
            .withZone(ZoneId.systemDefault())
            .format(Instant.parse(value))
    }.getOrDefault(value)

@Composable
internal fun Map<String, Int>.label(value: String): String = get(value)?.let { stringResource(it) } ?: value
