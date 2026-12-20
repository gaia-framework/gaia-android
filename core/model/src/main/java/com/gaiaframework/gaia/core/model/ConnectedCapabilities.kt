package com.gaiaframework.gaia.core.model

object ConnectedCapabilities {
    private val common = setOf("calendar.read", "calendar.write", "contacts.read", "contacts.write")
    val google = common + services("gmail", "drive")
    val microsoft = common + services("outlook", "onedrive")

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
