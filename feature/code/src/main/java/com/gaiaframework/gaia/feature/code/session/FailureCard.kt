package com.gaiaframework.gaia.feature.code.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.Checkout
import com.gaiaframework.code.CodeAction
import com.gaiaframework.code.CodeDecision
import com.gaiaframework.code.CodeSession
import com.gaiaframework.code.ProjectChange
import com.gaiaframework.code.acknowledgment
import com.gaiaframework.code.failureDescription
import com.gaiaframework.gaia.feature.code.CodeState
import com.gaiaframework.gaia.feature.code.CodeViewModel
import kotlinx.coroutines.launch

@Composable
internal fun FailureCard(
    state: CodeState,
    model: CodeViewModel,
    description: String,
    onContinue: () -> Unit,
    onView: () -> Unit,
) {
    val session = state.detail ?: return
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(description, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
            if (state.checkout != Checkout.CURRENT ||
                state.reconnecting
            ) {
                Text("Reconnect the host and refresh the checkout before retrying.")
            }
            if (session.canContinue == false) Text("The checkout is unavailable. Check access or start a new task.")
            RecoveryActions(state, model, session, onView, onContinue)
            FailureOrganization(state, model, session)
        }
    }
}

@Composable
private fun RecoveryActions(
    state: CodeState,
    model: CodeViewModel,
    session: CodeSession,
    onView: () -> Unit,
    onContinue: () -> Unit,
) {
    val permissions = state.permissions ?: return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (session.review != null) TextButton(onView) { Text("View changes") }
        if (CodeAction.RERUN.available(session, permissions)) {
            OutlinedButton({
                model.review(CodeDecision(session, CodeAction.RERUN, permissions))
            }, enabled = state.mayDecide && state.checkout == Checkout.CURRENT && !state.reconnecting) {
                Text(if (session.state == "failed") "Retry check" else "Rerun checks")
            }
        }
        if (state.showComposer) OutlinedButton(onContinue, enabled = !state.locked) { Text("Continue") }
    }
}

@Composable
private fun FailureOrganization(
    state: CodeState,
    model: CodeViewModel,
    session: CodeSession,
) {
    val catalog = state.projects ?: return
    val change = session.acknowledgment(state.permissions, catalog)
    if (change != null) {
        val message =
            if (change.acknowledged) {
                "Clear this alert and keep the task in Recent. The failure stays in history."
            } else {
                "Alert cleared. The failure remains in history."
            }
        Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        TextButton({ model.changeProject(catalog, change) }, enabled = !state.locked) {
            Text(if (change.acknowledged) "Acknowledge failure" else "Undo acknowledgment")
        }
    }
    if (state.permissions?.archive == true && !session.active) {
        val archive = !catalog.archived(session)
        TextButton(
            { model.changeProject(catalog, ProjectChange.Archive(session, archive)) },
            enabled =
                !state.locked && state.draft.isBlank(),
        ) {
            Text(if (archive) "Archive session" else "Restore session")
        }
    }
}

internal fun LazyListScope.failureDetails(
    state: CodeState,
    model: CodeViewModel,
    list: androidx.compose.foundation.lazy.LazyListState,
    focus: FocusRequester,
) {
    val session = state.detail ?: return
    val review = session.review
    val description = session.failureDescription() ?: return
    item {
        val scope = rememberCoroutineScope()
        val composerIndex = if (state.canAttach) 3 else 2
        FailureCard(state, model, description, onContinue = {
            scope.launch {
                list.scrollToItem(composerIndex)
                androidx.compose.runtime.withFrameNanos { }
                focus.requestFocus()
            }
        }, onView = {
            val start = composerIndex + (if (state.showComposer) 1 else 0) + (if (state.canShowScopes) 1 else 0)
            val checks = (state.diff ?: review)?.checks.orEmpty()
            scope.launch { list.scrollToItem(start + if (checks.isEmpty()) 0 else checks.size + 1) }
        })
    }
}
