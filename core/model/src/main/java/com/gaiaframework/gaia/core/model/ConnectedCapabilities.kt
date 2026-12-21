package com.gaiaframework.gaia.core.model

object ConnectedCapabilities {
    private val common = setOf("calendar.read", "calendar.write", "contacts.read", "contacts.write")
    val google = common + services("gmail", "drive")
    val microsoft = common + services("outlook", "onedrive")

    private val legacy =
        setOf("gmail.read", "gmail.send", "drive.read", "outlook.read", "outlook.send", "onedrive.read", "calendar.read", "calendar.write")

    // Older servers reject the version field. A removal still needs it even when no Desk permissions remain selected.
    fun editsDesk(
        saved: List<String>,
        selected: List<String>,
    ) = (saved + selected).any { it !in legacy }

    private fun services(
        mail: String,
        drive: String,
    ) = setOf(
        "$mail.read",
        "$mail.send",
        "$mail.drafts",
        "$mail.organize",
        "$drive.read",
        "$drive.create",
        "$drive.write",
    )
}
