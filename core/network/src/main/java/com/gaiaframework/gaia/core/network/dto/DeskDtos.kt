package com.gaiaframework.gaia.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class DeskMessageRequestDto(
    val provider: String,
    val providerAccountId: String,
    val messageId: String,
)

@Serializable
data class DeskMessageLinkDto(
    val url: String,
)

@Serializable
data class DeskInputDto(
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
    val recipientSources: List<DeskRecipientDto>? = null,
    val id: String? = null,
    val revision: Int? = null,
    val otherEmails: List<String>? = null,
    val importantDate: String? = null,
    val relationship: String? = null,
    val sourceDocumentId: String? = null,
    val replySubject: String? = null,
    val replyBody: String? = null,
)

@Serializable
data class DeskItemDto(
    val id: String,
    val revision: Int,
    val status: String,
    val createdAt: String,
    val expiresAt: String,
    val input: DeskInputDto,
    val details: List<String>,
    val digest: String,
    val result: String? = null,
)

@Serializable
data class DeskEntryDto(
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

@Serializable
data class DeskHomeDto(
    val items: List<DeskItemDto>,
    val contacts: List<DeskEntryDto>,
)

@Serializable
data class DeskResultsDto(
    val entries: List<DeskEntryDto>,
    val partial: Boolean,
)

@Serializable
data class DeskDraftCheckDto(
    val status: String,
)

@Serializable
data class DeskDecisionDto(
    val decision: String,
    val revision: Int,
    val digest: String,
    val reviewVersion: Int,
)

@Serializable
data class DeskSearchDto(
    val source: String,
    val provider: String,
    val providerAccountId: String,
    val query: String,
)

@Serializable
data class DeskFollowUpDto(
    val id: String,
    val provider: String,
    val providerAccountId: String,
    val messageId: String,
    val expectedEmail: String,
    val dueAt: String,
    val timeZone: String,
    val status: String,
    val checkedAt: String? = null,
)

@Serializable
data class DeskFollowUpsDto(
    val items: List<DeskFollowUpDto>,
)

@Serializable
data class NewDeskFollowUpDto(
    val provider: String,
    val providerAccountId: String,
    val messageId: String,
    val version: String,
    val expectedEmail: String,
    val dueAt: String,
    val timeZone: String,
)

@Serializable
data class CancelDeskScheduleDto(
    val cancelled: Boolean,
)

@Serializable
data class DeskRecipientDto(
    val provider: String,
    val providerAccountId: String? = null,
    val id: String,
    val version: String,
    val email: String,
)
