package com.gaiaframework.gaia.feature.integrations.desk

import com.gaiaframework.gaia.core.domain.features.DeskRepository
import com.gaiaframework.gaia.core.model.desk.DeskEntry
import com.gaiaframework.gaia.core.model.desk.DeskFollowUp
import com.gaiaframework.gaia.core.model.desk.DeskResults
import com.gaiaframework.gaia.core.model.desk.NewDeskFollowUp
import com.gaiaframework.gaia.core.model.desk.mailDeadline
import java.time.Instant

internal sealed interface FollowAction {
    data object Refresh : FollowAction

    data class Sent(
        val account: DeskAccount,
    ) : FollowAction

    data class Track(
        val request: NewDeskFollowUp,
    ) : FollowAction

    data class Stop(
        val item: DeskFollowUp,
    ) : FollowAction
}

internal data class FollowUpState(
    val items: List<DeskFollowUp>? = null,
    val account: DeskAccount? = null,
    val sent: DeskResults? = null,
) {
    suspend fun apply(
        action: FollowAction,
        repository: DeskRepository,
    ): FollowUpState =
        when (action) {
            FollowAction.Refresh -> FollowUpState(repository.followUps())
            is FollowAction.Sent -> find(action.account, repository)
            is FollowAction.Track -> track(action.request, repository)
            is FollowAction.Stop -> {
                check(action.item in items.orEmpty())
                repository.stopTracking(action.item.id)
                FollowUpState(requireNotNull(items) - action.item)
            }
        }

    private suspend fun find(
        selected: DeskAccount,
        repository: DeskRepository,
    ): FollowUpState {
        check(selected.canReply && items != null)
        val result = repository.search("mail", selected.provider, requireNotNull(selected.id), "in:sent")
        return copy(account = selected, sent = result.copy(entries = result.entries.filter { it.followable() }))
    }

    private suspend fun track(
        request: NewDeskFollowUp,
        repository: DeskRepository,
    ): FollowUpState {
        val sender = requireNotNull(account)
        check(request.provider == sender.provider && request.providerAccountId == sender.id)
        val source = requireNotNull(sent).entries.single { it.id == request.messageId }
        check(source.followable() && source.followUpEmail == request.expectedEmail && source.version == request.version)
        check(requireNotNull(mailDeadline(request.dueAt)).isAfter(Instant.now()))
        return FollowUpState(listOf(repository.track(request)) + requireNotNull(items))
    }
}

private fun DeskEntry.followable() = kind == "mail" && id.isNotBlank() && !version.isNullOrBlank() && !followUpEmail.isNullOrBlank()
