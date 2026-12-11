package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.IdentityEdit
import com.gaiaframework.gaia.core.model.IdentityEntry
import com.gaiaframework.gaia.core.model.IdentityFilter
import com.gaiaframework.gaia.core.model.IdentityMode
import com.gaiaframework.gaia.core.model.IdentityPage
import com.gaiaframework.gaia.core.model.IdentityRemovalImpact
import com.gaiaframework.gaia.core.model.IdentitySettings
import com.gaiaframework.gaia.core.model.IdentitySupportingRecords

interface IdentityRepository {
    suspend fun settings(assistantId: String?): IdentitySettings

    suspend fun setMode(
        assistantId: String?,
        mode: IdentityMode,
        revision: Long,
    ): IdentitySettings

    suspend fun journal(
        assistantId: String?,
        filter: IdentityFilter,
        cursor: String?,
    ): IdentityPage

    suspend fun changes(
        assistantId: String?,
        projectId: String?,
        cursor: String?,
    ): IdentityPage

    suspend fun share(
        assistantId: String,
        entry: IdentityEntry,
    ): IdentityEntry

    suspend fun profile(
        assistantId: String?,
        projectId: String?,
    ): List<IdentityEntry>

    suspend fun supporting(
        assistantId: String?,
        entryId: String,
    ): IdentitySupportingRecords

    suspend fun revisions(
        assistantId: String?,
        entryId: String,
    ): List<IdentityEntry>

    suspend fun update(
        assistantId: String?,
        entryId: String,
        edit: IdentityEdit,
    ): IdentityEntry

    suspend fun forget(
        assistantId: String?,
        entryId: String,
        revision: Long,
    )

    suspend fun reflect(
        assistantId: String?,
        projectId: String?,
    ): Int

    suspend fun impact(
        assistantId: String?,
        entryId: String?,
    ): IdentityRemovalImpact

    suspend fun reset(assistantId: String?)
}
