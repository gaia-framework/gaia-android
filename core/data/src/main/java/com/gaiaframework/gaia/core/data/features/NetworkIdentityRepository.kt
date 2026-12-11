package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.IdentityRepository
import com.gaiaframework.gaia.core.model.AffectedTendency
import com.gaiaframework.gaia.core.model.IdentityEdit
import com.gaiaframework.gaia.core.model.IdentityEntry
import com.gaiaframework.gaia.core.model.IdentityFilter
import com.gaiaframework.gaia.core.model.IdentityKind
import com.gaiaframework.gaia.core.model.IdentityMode
import com.gaiaframework.gaia.core.model.IdentityPage
import com.gaiaframework.gaia.core.model.IdentityReceipt
import com.gaiaframework.gaia.core.model.IdentityRemovalImpact
import com.gaiaframework.gaia.core.model.IdentitySettings
import com.gaiaframework.gaia.core.model.IdentitySupportingRecords
import com.gaiaframework.gaia.core.model.IdentityVoiceRoute
import com.gaiaframework.gaia.core.model.IdentityWorker
import com.gaiaframework.gaia.core.model.RelatedIdentityEntry
import com.gaiaframework.gaia.core.network.IdentityApi
import com.gaiaframework.gaia.core.network.dto.IdentityEditDto
import com.gaiaframework.gaia.core.network.dto.IdentityEntryDto
import com.gaiaframework.gaia.core.network.dto.IdentitySettingsDto
import com.gaiaframework.gaia.core.network.dto.SetIdentityModeDto
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import javax.inject.Inject

class NetworkIdentityRepository
    @Inject
    constructor(
        private val api: IdentityApi,
    ) : IdentityRepository {
        override suspend fun settings(assistantId: String?) = api.settings(root(assistantId)).toDomain()

        override suspend fun setMode(
            assistantId: String?,
            mode: IdentityMode,
            revision: Long,
        ) = api.setMode(root(assistantId), SetIdentityModeDto(mode.name.lowercase(), revision)).toDomain()

        override suspend fun journal(
            assistantId: String?,
            filter: IdentityFilter,
            cursor: String?,
        ): IdentityPage {
            val parameters =
                mapOf(
                    "query" to filter.query.trim().takeIf(String::isNotEmpty),
                    "kind" to filter.kind?.name?.lowercase(),
                    "projectId" to filter.projectId,
                    "author" to filter.author,
                    "status" to filter.status,
                    "from" to filter.from,
                    "to" to filter.to,
                    "limit" to filter.limit?.toString(),
                    "cursor" to cursor,
                ).mapNotNull { (key, value) -> value?.let { key to it } }.toMap()
            val page = api.journal(root(assistantId), parameters)
            return IdentityPage(page.entries.map(IdentityEntryDto::toDomain), page.nextCursor)
        }

        override suspend fun changes(
            assistantId: String?,
            projectId: String?,
            cursor: String?,
        ): IdentityPage {
            val page = api.changes(root(assistantId), projectId, cursor)
            return IdentityPage(page.entries.map(IdentityEntryDto::toDomain), page.nextCursor)
        }

        override suspend fun share(
            assistantId: String,
            entry: IdentityEntry,
        ) = api.share(root(assistantId), entry.id, IdentityEditDto(entry.revision)).toDomain()

        override suspend fun profile(
            assistantId: String?,
            projectId: String?,
        ) = api.profile(root(assistantId), projectId).entries.map(IdentityEntryDto::toDomain)

        override suspend fun supporting(
            assistantId: String?,
            entryId: String,
        ): IdentitySupportingRecords {
            val detail = api.detail(root(assistantId), entryId)
            return IdentitySupportingRecords(
                detail.related.map { RelatedIdentityEntry(it.relation, it.entry.toDomain()) },
                detail.actions.map { IdentityReceipt(it.functionName, it.status) },
            )
        }

        override suspend fun revisions(
            assistantId: String?,
            entryId: String,
        ) = api.revisions(root(assistantId), entryId).entries.map(IdentityEntryDto::toDomain)

        override suspend fun update(
            assistantId: String?,
            entryId: String,
            edit: IdentityEdit,
        ) = api.update(root(assistantId), entryId, IdentityEditDto(edit.revision, edit.content, edit.pinned, edit.retired)).toDomain()

        override suspend fun forget(
            assistantId: String?,
            entryId: String,
            revision: Long,
        ) = api.forget(root(assistantId), entryId, revision)

        override suspend fun reflect(
            assistantId: String?,
            projectId: String?,
        ): Int {
            val request = buildJsonObject { put("projectId", projectId?.let(::JsonPrimitive) ?: JsonNull) }
            return api.reflect(root(assistantId), request).queued
        }

        override suspend fun impact(
            assistantId: String?,
            entryId: String?,
        ): IdentityRemovalImpact {
            val root = root(assistantId)
            val impact = if (entryId == null) api.journalImpact(root) else api.entryImpact(root, entryId)
            return IdentityRemovalImpact(
                impact.entries,
                impact.derivedEntries,
                impact.sharedLessons,
                impact.affectedTendenciesTruncated,
                impact.affectedTendencies.map { AffectedTendency(it.id, it.content) },
            )
        }

        override suspend fun reset(assistantId: String?) = api.reset(root(assistantId))

        private fun root(id: String?): String {
            if (id == null) return "me"
            require(id.matches(Regex("[A-Za-z0-9_:-][A-Za-z0-9._:-]{0,159}"))) { "Invalid Assistant ID" }
            return "assistants/$id"
        }
    }

private fun IdentitySettingsDto.toDomain() =
    IdentitySettings(
        IdentityMode.valueOf(mode.uppercase()),
        available,
        learningAvailable,
        revision,
        conversationLearningEnabled,
        historyEnabled,
        reflectionConfigured,
        shadow,
        voiceRoutes?.mapValues { (_, flags) -> IdentityVoiceRoute(flags.profile, flags.selfMemoryTools, flags.learnsFromFinalSpeech) },
        worker?.let { IdentityWorker(it.status, it.lastSeenAt, it.oldestPendingAgeMs) },
    )

private fun IdentityEntryDto.toDomain() =
    IdentityEntry(
        id,
        IdentityKind.valueOf(kind.uppercase()),
        content,
        projectId,
        conversationId,
        messageId,
        evidence,
        occurredAt,
        recordedAt,
        revision,
        pinned,
        retired,
        author,
        previousContent,
        causeEntryId,
    )
