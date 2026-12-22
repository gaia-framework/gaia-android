package com.gaiaframework.gaia.feature.integrations.desk

import com.gaiaframework.gaia.core.model.desk.DeskHome
import com.gaiaframework.gaia.core.model.desk.DeskItem
import com.gaiaframework.gaia.feature.integrations.R

internal val fileOperations = listOf("document", "folder", "edit", "compare", "rename", "copy", "move")

internal enum class DeskSection(
    val label: Int,
    val savedLabel: Int,
) {
    MAIL(R.string.desk_mail, R.string.desk_saved_drafts),
    PEOPLE(R.string.desk_people, R.string.desk_contacts),
    FILES(R.string.desk_files, R.string.desk_saved_files),
}

internal class DeskPage(
    items: List<DeskItem>,
) {
    val empty = items.isEmpty()
    val pending: List<DeskItem>
    val saved: List<DeskItem>
    val recent: List<DeskItem>

    init {
        val (awaiting, history) = items.partition { it.status == "pending" }
        val (documents, activity) = history.partition { it.status == "completed" && it.input.kind in savedKinds }
        pending = awaiting
        saved = documents
        recent = activity
    }
}

private val savedKinds = setOf("draft", "document")

internal fun DeskHome.pages(): Map<DeskSection, DeskPage> {
    val groups =
        items.groupBy {
            when (it.input.kind) {
                "contact" -> DeskSection.PEOPLE
                in fileOperations -> DeskSection.FILES
                else -> DeskSection.MAIL
            }
        }
    return DeskSection.entries.associateWith { DeskPage(groups[it].orEmpty()) }
}
