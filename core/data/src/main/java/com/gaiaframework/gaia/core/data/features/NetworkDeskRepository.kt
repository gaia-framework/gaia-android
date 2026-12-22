package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.DeskConflict
import com.gaiaframework.gaia.core.domain.features.DeskRepository
import com.gaiaframework.gaia.core.domain.features.DraftStatus
import com.gaiaframework.gaia.core.model.GaiaServiceException
import com.gaiaframework.gaia.core.model.desk.DeskBriefing
import com.gaiaframework.gaia.core.model.desk.DeskBriefingSchedule
import com.gaiaframework.gaia.core.model.desk.DeskEntry
import com.gaiaframework.gaia.core.model.desk.DeskFollowUp
import com.gaiaframework.gaia.core.model.desk.DeskHome
import com.gaiaframework.gaia.core.model.desk.DeskInput
import com.gaiaframework.gaia.core.model.desk.DeskItem
import com.gaiaframework.gaia.core.model.desk.DeskRecipient
import com.gaiaframework.gaia.core.model.desk.DeskResults
import com.gaiaframework.gaia.core.model.desk.NewDeskFollowUp
import com.gaiaframework.gaia.core.model.desk.canDecide
import com.gaiaframework.gaia.core.model.desk.downloadable
import com.gaiaframework.gaia.core.model.desk.hasValidIdentity
import com.gaiaframework.gaia.core.model.desk.isDeskId
import com.gaiaframework.gaia.core.model.desk.mailDeadline
import com.gaiaframework.gaia.core.network.DeskApi
import com.gaiaframework.gaia.core.network.dto.DeskBriefingDto
import com.gaiaframework.gaia.core.network.dto.DeskBriefingScheduleDto
import com.gaiaframework.gaia.core.network.dto.DeskDecisionDto
import com.gaiaframework.gaia.core.network.dto.DeskEntryDto
import com.gaiaframework.gaia.core.network.dto.DeskFollowUpDto
import com.gaiaframework.gaia.core.network.dto.DeskInputDto
import com.gaiaframework.gaia.core.network.dto.DeskItemDto
import com.gaiaframework.gaia.core.network.dto.DeskMessageRequestDto
import com.gaiaframework.gaia.core.network.dto.DeskRecipientDto
import com.gaiaframework.gaia.core.network.dto.DeskSearchDto
import com.gaiaframework.gaia.core.network.dto.NewDeskFollowUpDto
import com.gaiaframework.gaia.core.network.mappedApiCall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.URI
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlin.coroutines.coroutineContext

private const val EXPORT_LIMIT = 10L * 1024 * 1024

class NetworkDeskRepository
    @Inject
    constructor(
        private val api: DeskApi,
    ) : DeskRepository {
        override suspend fun briefings() = api.briefings().items.map { it.domain() }

        override suspend fun scheduleBriefing(schedule: DeskBriefingSchedule): DeskBriefing {
            // Other clients may have newer time-zone data. Existing entries must remain removable.
            require(schedule.timeZone in ZoneId.getAvailableZoneIds())
            val created = api.scheduleBriefing(schedule.dto()).domain()
            check(created.schedule == schedule)
            return created
        }

        override suspend fun removeBriefing(id: String) {
            require(isDeskId(id))
            check(api.removeBriefing(id).cancelled)
        }

        override suspend fun followUps() = api.followUps().items.map { it.domain() }

        override suspend fun track(request: NewDeskFollowUp): DeskFollowUp {
            val created = api.track(request.dto()).domain()
            check(created.provider == request.provider && created.providerAccountId == request.providerAccountId)
            check(created.messageId == request.messageId && created.expectedEmail == request.expectedEmail)
            check(requireNotNull(mailDeadline(created.dueAt)) == mailDeadline(request.dueAt) && created.timeZone == request.timeZone)
            return created
        }

        override suspend fun stopTracking(id: String) {
            require(isDeskId(id))
            check(api.stopTracking(id).cancelled)
        }

        override suspend fun home(): DeskHome {
            val value = api.home()
            return DeskHome(value.items.map { it.domain() }, value.contacts.map { it.domain() })
        }

        override suspend fun item(id: String): DeskItem {
            require(isDeskId(id))
            return api.item(id).domain().also { require(it.id == id) }
        }

        override suspend fun messageLink(
            provider: String,
            accountId: String,
            messageId: String,
        ): String {
            val allowed =
                when (provider) {
                    "google" -> setOf("mail.google.com")
                    "microsoft" -> setOf("outlook.office.com", "outlook.office365.com", "outlook.live.com")
                    else -> throw DeskConflict()
                }
            require(accountId.isNotBlank() && messageId.isNotBlank())
            val response = api.messageLink(DeskMessageRequestDto(provider, accountId, messageId))
            // Parse the whole authority to exclude userinfo and non-default ports on all Android versions.
            val link = runCatching { URI(response.url) }.getOrNull() ?: throw DeskConflict()
            val authority = link.rawAuthority?.lowercase()?.removeSuffix(":443")
            if (link.scheme != "https" || authority !in allowed || link.host?.lowercase() !in allowed) throw DeskConflict()
            return response.url
        }

        override suspend fun search(
            source: String,
            provider: String,
            accountId: String,
            query: String,
        ): DeskResults {
            val value = mappedApiCall { api.search(DeskSearchDto(source, provider, accountId, query)) }
            return DeskResults(value.entries.map { it.domain() }, value.partial)
        }

        override suspend fun prepare(
            input: DeskInput,
            previous: DeskItem?,
        ): DeskItem =
            try {
                mappedApiCall {
                    if (previous != null) verifyPending(previous, approve = true)
                    api.prepare(input.dto(previous))
                }.domain().also { it.verifyPreview(input, previous) }
            } catch (error: GaiaServiceException) {
                // A competing decision or expiry can win between the fresh read and the conditional save.
                if (previous != null && error.statusCode in setOf(404, 409)) throw DeskConflict()
                throw error
            }

        override suspend fun decide(
            reviewed: DeskItem,
            approve: Boolean,
        ): DeskItem {
            verifyPending(reviewed, approve)
            val decision = DeskDecisionDto(if (approve) "approve" else "cancel", reviewed.revision, reviewed.digest, reviewVersion = 1)
            return api.decide(reviewed.id, decision).domain().also { it.verifyReceipt(reviewed, approve) }
        }

        private suspend fun verifyPending(
            reviewed: DeskItem,
            approve: Boolean,
        ) {
            require(reviewed.status == "pending" && reviewed.hasValidIdentity())
            verifyCurrent(reviewed)
            if (!reviewed.canDecide(approve, Instant.now())) throw DeskConflict()
        }

        private suspend fun verifyCurrent(reviewed: DeskItem) {
            if (item(reviewed.id) != reviewed) throw DeskConflict()
            coroutineContext.ensureActive()
        }

        override suspend fun checkDraft(reviewed: DeskItem): DraftStatus {
            require(reviewed.status == "completed" && reviewed.input.kind == "draft")
            require(reviewed.input.provider in setOf("google", "microsoft"))
            verifyCurrent(reviewed)
            return when (api.checkDraft(reviewed.id).status) {
                "unchanged" -> DraftStatus.UNCHANGED
                "changed" -> DraftStatus.CHANGED
                else -> DraftStatus.UNAVAILABLE
            }
        }

        override suspend fun download(reviewed: DeskItem): ByteArray =
            withContext(Dispatchers.IO) {
                require(reviewed.downloadable)
                verifyCurrent(reviewed)
                api.download(reviewed.id).use { response ->
                    require(response.contentLength() <= EXPORT_LIMIT)
                    val stream = response.byteStream()
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        ensureActive()
                        val count = stream.read(buffer)
                        if (count < 0) break
                        require(output.size().toLong() + count <= EXPORT_LIMIT)
                        output.write(buffer, 0, count)
                    }
                    require(output.size() > 0)
                    checkedExport(reviewed, output.toByteArray())
                }
            }
    }

private fun checkedExport(
    reviewed: DeskItem,
    bytes: ByteArray,
): ByteArray {
    val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    val evidence = reviewed.details.getOrNull(1)
    val matches = evidence?.endsWith(" · ${bytes.size} bytes · SHA-256 $hash") == true
    if (reviewed.details.firstOrNull() != "Private to your GAIA account" || !matches) {
        bytes.fill(0)
        throw DeskConflict()
    }
    return bytes
}

private fun DeskItem.verifyPreview(
    requested: DeskInput,
    previous: DeskItem?,
) {
    val expected = if (requested.kind in setOf("compare", "summary")) "completed" else "pending"
    val nextRevision = (previous?.revision ?: 0) + 1
    val sameRecord = previous == null || previous.id == id
    if (!sameRecord || revision != nextRevision || !hasValidIdentity()) throw DeskConflict()
    if (status != expected || input != requested) throw DeskConflict()
}

private fun DeskItem.verifyReceipt(
    reviewed: DeskItem,
    approved: Boolean,
) {
    val validStatus = if (approved) status in setOf("completed", "dispatching", "unknown", "failed") else status == "cancelled"
    // Only execution state, result and retention may change after a bound decision.
    val expected = reviewed.copy(status = status, result = result, expiresAt = expiresAt)
    if (!validStatus || this != expected) throw DeskConflict()
}

private fun DeskEntryDto.domain() =
    DeskEntry(
        id = id,
        title = title,
        detail = detail,
        email = email,
        version = version,
        kind = kind,
        phone = phone,
        alias = alias,
        followUpEmail = followUpEmail,
        otherEmails = otherEmails,
        importantDate = importantDate,
        relationship = relationship,
        mailState = mailState,
        canReply = canReply,
    )

private fun DeskItemDto.domain(): DeskItem {
    require(isDeskId(id))
    return DeskItem(id, revision, status, createdAt, expiresAt, input.domain(), details, digest, result)
}

private fun DeskInputDto.domain() =
    DeskInput(
        kind = kind,
        provider = provider,
        title = title,
        providerAccountId = providerAccountId,
        body = body,
        email = email,
        alias = alias,
        phone = phone,
        to = to,
        cc = cc,
        bcc = bcc,
        resourceId = resourceId,
        version = version,
        destinationId = destinationId,
        format = format,
        action = action,
        ids = ids,
        attachmentId = attachmentId,
        otherEmails = otherEmails,
        importantDate = importantDate,
        relationship = relationship,
        sourceDocumentId = sourceDocumentId,
        replySubject = replySubject,
        replyBody = replyBody,
        recipientSources = recipientSources?.map { DeskRecipient(it.provider, it.providerAccountId, it.id, it.version, it.email) },
    )

private fun DeskInput.dto(previous: DeskItem?) =
    DeskInputDto(
        kind = kind,
        provider = provider,
        title = title,
        providerAccountId = providerAccountId,
        body = body,
        email = email,
        alias = alias,
        phone = phone,
        to = to,
        cc = cc,
        bcc = bcc,
        resourceId = resourceId,
        version = version,
        destinationId = destinationId,
        format = format,
        action = action,
        ids = ids,
        attachmentId = attachmentId,
        otherEmails = otherEmails,
        importantDate = importantDate,
        relationship = relationship,
        sourceDocumentId = sourceDocumentId,
        replySubject = replySubject,
        replyBody = replyBody,
        recipientSources = recipientSources?.map { DeskRecipientDto(it.provider, it.providerAccountId, it.id, it.version, it.email) },
        id = previous?.id,
        revision = previous?.revision,
    )

private fun DeskFollowUpDto.domain(): DeskFollowUp {
    require(isDeskId(id))
    return DeskFollowUp(id, provider, providerAccountId, messageId, expectedEmail, dueAt, timeZone, status, checkedAt)
}

private fun NewDeskFollowUp.dto() = NewDeskFollowUpDto(provider, providerAccountId, messageId, version, expectedEmail, dueAt, timeZone)

private fun DeskBriefingDto.domain(): DeskBriefing {
    require(isDeskId(id))
    val schedule = DeskBriefingSchedule(provider, providerAccountId, timeZone, localTime, lookbackHours, weekdaysOnly)
    return DeskBriefing(id, schedule, status, checkedAt, unread, partial)
}

private fun DeskBriefingSchedule.dto() =
    DeskBriefingScheduleDto(provider, providerAccountId, timeZone, localTime, lookbackHours, weekdaysOnly)
