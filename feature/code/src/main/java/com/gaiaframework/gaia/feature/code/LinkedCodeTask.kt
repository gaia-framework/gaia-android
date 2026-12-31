package com.gaiaframework.gaia.feature.code

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.feature.code.projects.AutomationDialogs
import com.gaiaframework.gaia.feature.code.session.SessionDetail
import kotlinx.coroutines.flow.first

internal fun CodeViewModel.recheckLinked(
    origin: String,
    id: String,
) {
    if (state.value.detail?.id != id) return
    back(checkUncertain = true) { refresh(requested = id, origin = origin) }
}

internal fun CodeState.canRefresh(
    origin: String?,
    requested: String?,
): Boolean = !locked && (origin == null || requested != null)

/** The chat sheet can inspect only its selected task. Never fall back to the account-wide session browser. */
@Composable
fun LinkedCodeTask(
    model: CodeViewModel,
    origin: String,
    id: String,
    back: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val refresh = { model.refresh(requested = id, origin = origin) }
    LaunchedEffect(model, lifecycle, origin, id) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            model.state.first { !it.busy }
            refresh()
        }
    }
    PollTask(model, state)
    Column(
        Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .imePadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back to tasks in this chat") }
            Text("Task details", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = refresh, enabled = !state.locked) { Icon(Icons.Outlined.Refresh, "Refresh task") }
        }
        Status(state, model) { model.recheckLinked(origin, id) }
        if (state.enabled && state.detail?.id == id) {
            AutomationDialogs(state, model)
            SessionDetail(state, model)
        } else if (!state.busy && state.permissions != null && state.error == null) {
            Text("This task is no longer available in this chat.")
        }
    }
}
