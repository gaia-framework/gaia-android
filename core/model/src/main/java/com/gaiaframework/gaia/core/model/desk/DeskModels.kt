package com.gaiaframework.gaia.core.model.desk

data class DeskInput(
    val kind: String,
    val provider: String,
    val title: String,
    val providerAccountId: String? = null,
    val body: String? = null,
    val email: String? = null,
    val alias: String? = null,
    val phone: String? = null,
    val to: List<String>? = null,
    val cc: List<String>? = null,
    val bcc: List<String>? = null,
    val resourceId: String? = null,
    val version: String? = null,
    val destinationId: String? = null,
    val format: String? = null,
    val action: String? = null,
    val ids: List<String>? = null,
    val attachmentId: String? = null,
    val recipientSources: List<DeskRecipient>? = null,
    val otherEmails: List<String>? = null,
    val importantDate: String? = null,
    val relationship: String? = null,
    val sourceDocumentId: String? = null,
    val replySubject: String? = null,
    val replyBody: String? = null,
)

data class DeskItem(
    val id: String,
    val revision: Int,
    val status: String,
    val createdAt: String,
    val expiresAt: String,
    val input: DeskInput,
    val details: List<String>,
    val digest: String,
    val result: String? = null,
)

data class DeskEntry(
    val id: String,
    val title: String,
    val detail: String,
    val email: String? = null,
    val version: String? = null,
    val kind: String? = null,
    val phone: String? = null,
    val alias: String? = null,
    val followUpEmail: String? = null,
    val otherEmails: List<String>? = null,
    val importantDate: String? = null,
    val relationship: String? = null,
    val mailState: String? = null,
    val canReply: Boolean? = null,
)

data class DeskHome(
    val items: List<DeskItem>,
    val contacts: List<DeskEntry>,
)

data class DeskResults(
    val entries: List<DeskEntry>,
    val partial: Boolean,
)

data class DeskRecipient(
    val provider: String,
    val providerAccountId: String? = null,
    val id: String,
    val version: String,
    val email: String,
)
