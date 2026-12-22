package com.gaiaframework.gaia.feature.integrations.desk

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.ui.DeskScheduleLookup
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import com.gaiaframework.gaia.core.ui.LocalDeskOpener
import com.gaiaframework.gaia.core.ui.LocalDeskScheduleLookup
import com.gaiaframework.gaia.feature.integrations.LocalGoogleIntegrations
import com.gaiaframework.gaia.feature.integrations.LocalMicrosoftIntegrations
import com.gaiaframework.gaia.feature.integrations.R

private data class DeskSession(
    val generation: Long,
    val model: DeskViewModel,
)

private val LocalDeskSession = staticCompositionLocalOf<DeskSession?> { null }
internal val LocalDeskChat = staticCompositionLocalOf<((String) -> Unit)?> { null }

@Composable
internal fun DeskSessionScope(
    generation: Long?,
    content: @Composable () -> Unit,
) {
    val model = hiltViewModel<DeskViewModel>()
    LaunchedEffect(generation) { model.session(generation) }
    val open = remember(model, generation) { { id: String? -> if (model.owner == generation) model.open(id) } }
    val schedules = remember(model, generation) { generation?.let { owner -> DeskScheduleLookup { model.verifySchedules(owner, it) } } }
    CompositionLocalProvider(
        LocalDeskScheduleLookup provides schedules,
        LocalDeskOpener provides open.takeIf { generation != null },
        LocalDeskSession provides generation?.let { DeskSession(it, model) },
        content = content,
    )
}

/** Render inside the signed-in navigation guard, while provider state also observes sign-out. */
@Composable
fun DeskOverlay(ask: ((String) -> Unit)?) {
    val (generation, model) = LocalDeskSession.current ?: return
    val state by model.state.collectAsStateWithLifecycle()
    if (model.owner != generation || !state.open) return
    val google by requireNotNull(LocalGoogleIntegrations.current).state.collectAsStateWithLifecycle()
    val microsoft by requireNotNull(LocalMicrosoftIntegrations.current).state.collectAsStateWithLifecycle()
    val local = DeskAccount("local", null, stringResource(R.string.desk_private))
    key(generation) {
        CompositionLocalProvider(LocalDeskChat provides ask) {
            DeskPanel(state, model, listOf(local) + deskAccounts(google, microsoft))
        }
    }
}

@Composable
internal fun DeskPanel(
    state: DeskState,
    model: DeskViewModel,
    accounts: List<DeskAccount>,
) {
    var discard by remember { mutableStateOf(false) }
    val editing = state.editor != null && state.editor.search == null
    val back = { if (editing) discard = true else model.back() }
    Dialog(
        onDismissRequest = back,
        properties =
            DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnClickOutside = false,
                securePolicy = SecureFlagPolicy.SecureOn,
            ),
    ) {
        DeskBody(state, model, accounts, back)
        if (discard) {
            ConfirmDiscard({ discard = false }) {
                discard = false
                model.back()
            }
        }
    }
}

@Composable
internal fun DeskBody(
    state: DeskState,
    model: DeskViewModel,
    accounts: List<DeskAccount>,
    back: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Box(Modifier.safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 780.dp).fillMaxSize().padding(horizontal = 16.dp)) {
                DeskHeader(state, back) { model.load(state.review?.id) }
                HorizontalDivider()
                state.issue?.let {
                    Text(
                        stringResource(deskIssues.getValue(it)),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(vertical = 10.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                DeskContent(state, model, accounts)
            }
        }
    }
}

@Composable
private fun DeskContent(
    state: DeskState,
    model: DeskViewModel,
    accounts: List<DeskAccount>,
) {
    val editor = state.editor
    // Only retain the home section and scroll position. Reviews and editors contain private data.
    val homeState = rememberSaveableStateHolder()
    when {
        state.briefings != null -> MailBriefings(state, accounts, model::briefing)
        state.followUps != null -> FollowUps(state, accounts, model, model::follow)
        editor?.search != null -> DeskSearch(editor, state.home, model, accounts, state.busy)
        editor != null -> DeskEdit(state, editor, model, accounts)
        state.review != null -> key(state.review.id, state.review.revision) { DeskReview(state, state.review, model, accounts) }
        else -> homeState.SaveableStateProvider("desk-home") { DeskHomePanel(state, model) }
    }
}

@Composable
private fun deskTitle(state: DeskState): String =
    when {
        state.briefings != null -> stringResource(R.string.desk_briefings)
        state.followUps != null -> stringResource(R.string.desk_follow)
        state.editor?.search != null -> stringResource(R.string.desk_find)
        state.editor != null -> deskKinds.label(state.editor.input.kind)
        state.review != null -> stringResource(R.string.desk_review_title)
        else -> stringResource(R.string.desk_panel_title)
    }

@Composable
private fun DeskHeader(
    state: DeskState,
    back: () -> Unit,
    refresh: () -> Unit,
) {
    val home = state.atHome
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        GaiaIconButton(
            label = stringResource(if (home) R.string.desk_close else R.string.desk_back),
            icon = if (home) Icons.Outlined.Close else Icons.AutoMirrored.Outlined.ArrowBack,
            onClick = back,
            enabled = !state.busy,
        )
        Text(deskTitle(state), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (state.editor == null) {
            GaiaIconButton(stringResource(R.string.desk_refresh), Icons.Outlined.Refresh, refresh, enabled = !state.busy)
        }
    }
}

private val DeskState.atHome get() = editor == null && review == null && followUps == null && briefings == null

@Composable
internal fun DeskSectionHeading(
    @StringRes id: Int,
) {
    Text(stringResource(id), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun DeskGuidance(
    @StringRes id: Int,
) {
    Text(stringResource(id), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ConfirmDiscard(
    dismiss: () -> Unit,
    discard: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.desk_discard)) },
        text = { Text(stringResource(R.string.desk_discard_hint)) },
        confirmButton = { TextButton(discard) { Text(stringResource(R.string.desk_drop)) } },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.desk_keep)) } },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
    )
}
