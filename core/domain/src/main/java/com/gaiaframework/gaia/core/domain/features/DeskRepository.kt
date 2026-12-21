package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.desk.DeskBriefing
import com.gaiaframework.gaia.core.model.desk.DeskBriefingSchedule
import com.gaiaframework.gaia.core.model.desk.DeskFollowUp
import com.gaiaframework.gaia.core.model.desk.DeskHome
import com.gaiaframework.gaia.core.model.desk.DeskInput
import com.gaiaframework.gaia.core.model.desk.DeskItem
import com.gaiaframework.gaia.core.model.desk.DeskResults
import com.gaiaframework.gaia.core.model.desk.NewDeskFollowUp

interface DeskRepository {
    suspend fun briefings(): List<DeskBriefing>

    suspend fun scheduleBriefing(schedule: DeskBriefingSchedule): DeskBriefing

    suspend fun removeBriefing(id: String)

    suspend fun followUps(): List<DeskFollowUp>

    suspend fun track(request: NewDeskFollowUp): DeskFollowUp

    suspend fun stopTracking(id: String)

    suspend fun home(): DeskHome

    suspend fun item(id: String): DeskItem

    suspend fun messageLink(
        provider: String,
        accountId: String,
        messageId: String,
    ): String

    suspend fun search(
        source: String,
        provider: String,
        accountId: String,
        query: String,
    ): DeskResults

    suspend fun prepare(
        input: DeskInput,
        previous: DeskItem?,
    ): DeskItem

    suspend fun decide(
        reviewed: DeskItem,
        approve: Boolean,
    ): DeskItem

    suspend fun checkDraft(reviewed: DeskItem): DraftStatus

    suspend fun download(reviewed: DeskItem): ByteArray
}

enum class DraftStatus { UNCHANGED, CHANGED, UNAVAILABLE }

class DeskConflict : IllegalStateException()
