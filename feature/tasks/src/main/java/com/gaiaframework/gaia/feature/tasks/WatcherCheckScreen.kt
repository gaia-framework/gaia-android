package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.WatcherCheck
import kotlinx.coroutines.CancellationException

@Composable
internal fun WatcherCheckScreen(
    watcherId: String,
    checkId: String,
    model: WatchersViewModel,
    history: () -> Unit,
) {
    var attempt by remember(watcherId, checkId) { mutableIntStateOf(0) }
    var check by remember(watcherId, checkId, attempt) { mutableStateOf<WatcherCheck?>(null) }
    var failed by remember(watcherId, checkId, attempt) { mutableStateOf(false) }
    LaunchedEffect(watcherId, checkId, attempt) {
        try {
            check = model.check(watcherId, checkId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text("Originating Watcher check", style = MaterialTheme.typography.headlineSmall)
        Text(checkId, style = MaterialTheme.typography.bodySmall)
        when {
            failed -> {
                Text("This check could not be loaded.")
                TextButton(onClick = { attempt++ }) { Text("Try again") }
            }
            check == null -> LinearProgressIndicator()
            else -> check?.let { WatcherReceipt(it) }
        }
        TextButton(onClick = history) { Text("Open Watcher history") }
    }
}

@Composable
internal fun WorkflowWatcherEvidence(
    link: WorkflowWatcherLink?,
    openRoute: (String) -> Unit,
) {
    if (link == null) return
    if (link.checkId == null) Text("This older per-item execution did not retain the individual check.")
    TextButton(onClick = { openRoute(link.route) }) {
        Text(if (link.checkId == null) "Open Watcher history" else "Open originating Watcher check")
    }
}
