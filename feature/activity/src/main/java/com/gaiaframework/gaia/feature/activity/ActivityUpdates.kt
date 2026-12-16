package com.gaiaframework.gaia.feature.activity

import com.gaiaframework.gaia.core.domain.features.ActivityFailure
import com.gaiaframework.gaia.core.domain.features.ActivityRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.model.activity.ActivityPage
import com.gaiaframework.gaia.core.model.activity.Assignment
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

internal fun UserEventRepository.activityUpdates() =
    merge(
        connected.drop(1).filter { it }.map { Unit },
        events.filter { it.type == "activity.changed" }.map { Unit },
    )

internal suspend fun ActivityRepository.reload(
    state: ActivityState,
    more: Boolean,
): ActivityState {
    if (state.draft != null && state.selected == null) {
        // A failed policy read must be recoverable without discarding or resubmitting the draft.
        return state.copy(capabilities = capabilities(), stale = false)
    }
    val capabilities =
        try {
            capabilities()
        } catch (_: ActivityFailure) {
            // Activity is useful on a server that only supports the source list.
            null
        }
    val selected = state.selected
    if (selected != null) {
        val latest = assignment(selected)
        return state.copy(capabilities = capabilities).display(latest, keepReview = true)
    }
    val previous = state.page.takeIf { more }
    val page = list(state.section, previous?.nextCursor)
    return state.copy(page = previous?.append(page) ?: page, capabilities = capabilities, stale = false)
}

private fun ActivityPage.append(next: ActivityPage): ActivityPage =
    next.copy(
        items = (items + next.items).associateBy { it.id }.values.toList(),
        nextCursor = next.nextCursor?.takeUnless { it == nextCursor },
        partial = (partial + next.partial).distinct(),
    )

internal fun ActivityState.display(
    value: Assignment,
    keepReview: Boolean = false,
): ActivityState {
    val same = keepReview && review?.snapshot == value
    val changed = keepReview && !same && review != null
    return copy(
        selected = value.item.sourceId,
        assignment = value,
        draft = draft.takeIf { value.item.status == "proposed" },
        review = review.takeIf { same },
        notice = if (changed) "This plan changed. Review the latest version before deciding." else notice,
        stale = false,
    )
}
