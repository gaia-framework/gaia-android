package com.gaiaframework.gaia.feature.integrations.desk

import com.gaiaframework.gaia.core.domain.features.DeskRepository
import com.gaiaframework.gaia.core.model.desk.DeskBriefing
import com.gaiaframework.gaia.core.model.desk.DeskBriefingSchedule

internal sealed interface BriefingAction {
    data object Refresh : BriefingAction

    data class Create(
        val account: DeskAccount,
        val schedule: DeskBriefingSchedule,
    ) : BriefingAction

    data class Remove(
        val briefing: DeskBriefing,
    ) : BriefingAction
}

internal data class DeskBriefings(
    val items: List<DeskBriefing>? = null,
) {
    fun eligible(account: DeskAccount): Boolean {
        val schedules = items ?: return false
        return account.canReply && schedules.size < 5 && schedules.none { it.schedule.matches(account) }
    }

    suspend fun apply(
        action: BriefingAction,
        repository: DeskRepository,
    ): DeskBriefings =
        when (action) {
            BriefingAction.Refresh -> DeskBriefings(repository.briefings())
            is BriefingAction.Create -> {
                check(action.schedule.matches(action.account) && eligible(action.account))
                DeskBriefings(listOf(repository.scheduleBriefing(action.schedule)) + requireNotNull(items))
            }
            is BriefingAction.Remove -> {
                check(action.briefing in items.orEmpty())
                repository.removeBriefing(action.briefing.id)
                DeskBriefings(requireNotNull(items) - action.briefing)
            }
        }
}

internal fun DeskBriefingSchedule.matches(account: DeskAccount) = provider == account.provider && providerAccountId == account.id
