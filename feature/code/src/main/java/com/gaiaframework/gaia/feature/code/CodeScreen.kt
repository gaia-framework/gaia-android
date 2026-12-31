package com.gaiaframework.gaia.feature.code

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.code.Checkout
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.designsystem.GaiaIconTile
import com.gaiaframework.gaia.feature.code.connection.PairDevice
import com.gaiaframework.gaia.feature.code.projects.AutomationDialogs
import com.gaiaframework.gaia.feature.code.session.SessionDetail
import com.gaiaframework.gaia.feature.code.session.SessionList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private const val POLL_MILLIS = 3_000L
private const val REVIEW_POLL_MILLIS = 15_000L

@Composable
fun CodeEntry(
    model: CodeViewModel,
    content: @Composable (Boolean) -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.discover() }
    }
    content(state.enabled)
}

@Composable
fun CodeScreen(
    model: CodeViewModel,
    requestedSession: String? = null,
    requestGeneration: Long = 0,
    returnToChat: (() -> Unit)? = null,
    manageGithub: (() -> Unit)? = null,
) {
    val state by model.state.collectAsStateWithLifecycle()
    ObserveCode(model, state, requestedSession, requestGeneration)
    val inspecting = state.detail != null || state.viewingNew
    val chatBack = returnToChat?.takeIf { requestedSession != null && requestedSession == state.detail?.id }
    BackHandler(inspecting && !state.locked) { chatBack?.invoke() ?: model.back() }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CodeHeader(state, model, inspecting, manageGithub, chatBack)
        Status(state, model)
        AutomationDialogs(state, model)
        if (state.enabled) {
            if (!state.openingTask(requestedSession)) SessionWorkspace(state, model, inspecting, manageGithub)
        } else if (state.permissions != null) {
            Text("Code isn’t available for this account or server. Ask the administrator to enable GAIA Code.")
        }
    }
}

private fun CodeState.openingTask(requestedSession: String?): Boolean = requestedSession != null && busy && detail == null && !viewingNew

private val CodeState.pageTitle: String
    get() =
        when {
            viewingNew -> "New task"
            detail != null -> "Task details"
            else -> "Code"
        }

@Composable
private fun CodeHeader(
    state: CodeState,
    model: CodeViewModel,
    inspecting: Boolean,
    manageGithub: (() -> Unit)?,
    chatBack: (() -> Unit)?,
) {
    BoxWithConstraints(Modifier.widthIn(max = 1240.dp).fillMaxWidth()) {
        val room = maxWidth / LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            if (inspecting) {
                IconButton(modifier = Modifier.size(48.dp), onClick = chatBack ?: { model.back() }, enabled = !state.locked) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, if (chatBack == null) "All sessions" else "Back to chat")
                }
            } else if (room >= 300.dp) {
                GaiaIconTile(Icons.Outlined.Code, Modifier.padding(end = 12.dp))
            }
            GaiaHeading(state.pageTitle, Modifier.weight(1f))
            if (!inspecting) {
                GitHubAccess(state, manageGithub, room >= 368.dp)
                if (state.canPair) PairDevice(model, enabled = !state.locked, showLabel = room >= 348.dp)
            }
            IconButton(modifier = Modifier.size(48.dp), onClick = { model.refresh() }, enabled = !state.locked) {
                Icon(Icons.Outlined.Refresh, "Refresh sessions")
            }
        }
    }
}

@Composable
private fun GitHubAccess(
    state: CodeState,
    manageGithub: (() -> Unit)?,
    showLabel: Boolean,
) {
    if (manageGithub == null || !state.enabled || state.permissions?.targets.isNullOrEmpty()) return
    if (showLabel) {
        TextButton(onClick = manageGithub, modifier = Modifier.heightIn(min = 48.dp), enabled = !state.locked) { Text("GitHub") }
    } else {
        IconButton(
            onClick = manageGithub,
            modifier = Modifier.size(48.dp),
            enabled = !state.locked,
        ) { Icon(Icons.Outlined.Link, "Manage GitHub") }
    }
}

@Composable
private fun SessionWorkspace(
    state: CodeState,
    model: CodeViewModel,
    inspecting: Boolean,
    manageGithub: (() -> Unit)?,
) {
    val navigationState = rememberLazyListState()
    BoxWithConstraints(Modifier.widthIn(max = 1240.dp).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val split = maxWidth >= 800.dp * LocalDensity.current.fontScale.coerceAtLeast(1f) && (inspecting || state.sessions.isNotEmpty())
        val listWidth = (maxWidth * 0.36f).coerceIn(320.dp, 420.dp)
        Row(
            modifier = Modifier.widthIn(max = if (split) maxWidth else 680.dp).fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (!inspecting || split) {
                Column(if (split) Modifier.width(listWidth) else Modifier.fillMaxWidth()) {
                    SessionList(state, model, navigationState, manageGithub)
                }
            }
            if (inspecting) {
                Column(Modifier.weight(1f)) {
                    key(state.detail?.id) { SessionDetail(state, model) }
                }
            } else if (split) {
                Column(
                    Modifier.weight(1f).align(Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GaiaIconTile(Icons.Outlined.Code)
                    Text("Choose a session", style = MaterialTheme.typography.titleLarge)
                    Metadata("Select a task to see its progress, history and changes.")
                }
            }
        }
    }
}

@Composable
internal fun Metadata(value: String) {
    Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun Status(
    state: CodeState,
    model: CodeViewModel,
    recheck: (() -> Unit)? = null,
) {
    androidx.compose.foundation.layout.Box(Modifier.widthIn(max = 1240.dp).fillMaxWidth().height(4.dp)) {
        if (state.busy || state.permissions == null && state.error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if (state.detail != null) CheckoutNotice(state.checkout)
    if (state.reconnecting && state.error == null) {
        Text("Reconnecting… Showing the last update.", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    state.error?.let {
        Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
    }
    if (state.uncertain != null) UncertainAction(model, state.busy, recheck)
}

@Composable
private fun UncertainAction(
    model: CodeViewModel,
    busy: Boolean,
    recheck: (() -> Unit)?,
) {
    Row {
        FilledTonalButton(onClick = model::retry, enabled = !busy) { Text("Retry request") }
        TextButton(onClick = recheck ?: { model.back(checkUncertain = true) }, enabled = !busy) {
            Text(if (recheck == null) "Check sessions" else "Check task")
        }
    }
}

@Composable private fun CheckoutNotice(checkout: Checkout) {
    val message =
        when (checkout) {
            Checkout.CURRENT -> return
            Checkout.CHANGED -> "Files changed since this review. Rerun checks to review the latest changes."
            Checkout.OFFLINE -> "Local Agent offline. Reconnect it to verify the saved review."
            Checkout.UNVERIFIED -> "Waiting for the Local Agent to verify this review."
        }
    Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun ObserveCode(
    model: CodeViewModel,
    state: CodeState,
    requested: String?,
    generation: Long,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Restore only an opaque selection. Fetch fresh permissions and membership before showing content.
    var selection by rememberSaveable(requested, generation) { mutableStateOf(requested) }
    LaunchedEffect(model, lifecycle, requested, generation) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val target = selection
            if (target == null) {
                model.enter()
            } else {
                model.state.first { !it.busy }
                model.refresh(requested = target)
            }
            model.state.collect { current ->
                if (!current.busy && current.permissions != null) selection = current.detail?.id
            }
        }
    }
    PollTask(model, state)
}

@Composable
internal fun PollTask(
    model: CodeViewModel,
    state: CodeState,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(model, lifecycle, state.detail?.id, state.detail?.active, state.pollable) {
        if (!state.pollable) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(if (state.detail?.active == true) POLL_MILLIS else REVIEW_POLL_MILLIS)
                model.poll()
            }
        }
    }
}
