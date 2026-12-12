package com.gaiaframework.gaia.feature.computers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.model.computers.Computer
import com.gaiaframework.gaia.core.model.computers.ComputerWorkspace

@Composable
fun ComputersScreen(
    viewModel: ComputersViewModel,
    openRoute: (String) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val selected = state.selected
    var setup by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmation by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(viewModel) { viewModel.refresh() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { PageHeading(selected, state.busy, viewModel) }
        computerFeedback(state, viewModel)
        if (selected == null) {
            ownedComputers(state, viewModel) { setup = "" }
            computerOffers(state) { setup = it }
        } else {
            item { ComputerSummary(selected, state, viewModel, openRoute) { confirmation = it } }
            computerWorkspaces(state, selected.id, openRoute, viewModel)
        }
    }

    setup?.let { option ->
        ComputerSetupDialog(option, state, { setup = null }) { name, profile ->
            viewModel.create(name, profile)
            setup = null
        }
    }

    if (selected != null) {
        confirmation?.let { action ->
            ComputerActionDialog(selected, action, { confirmation = null }) {
                viewModel.operate(selected.id, action)
                confirmation = null
            }
        }
    }
}

@Composable
private fun PageHeading(
    selected: Computer?,
    busy: Boolean,
    viewModel: ComputersViewModel,
) {
    Column {
        if (selected != null) TextButton(onClick = viewModel::backToList) { Text("Computers") }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                selected?.name ?: "Computers",
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineMedium,
            )
            TextButton(
                onClick = { if (selected == null) viewModel.refresh() else viewModel.open(selected) },
                enabled = !busy,
            ) { Text("Refresh") }
        }
        if (selected == null) SupportingText("Choose where GAIA runs your tools.")
    }
}

private fun LazyListScope.computerFeedback(
    state: ComputersState,
    viewModel: ComputersViewModel,
) {
    if (state.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
    state.message?.let { message ->
        item {
            Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium) {
                Text(message, Modifier.fillMaxWidth().padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
    state.pending?.takeUnless { state.busy }?.let {
        item { TextButton(onClick = viewModel::retryOriginal) { Text("Retry original ${it.action} request") } }
    }
}

private fun LazyListScope.ownedComputers(
    state: ComputersState,
    viewModel: ComputersViewModel,
    onAdd: () -> Unit,
) {
    val inventory = state.inventory ?: return
    item { SectionHeading("Your Computers") }
    item { Button(onClick = onAdd, enabled = !state.busy) { Text("Add Computer") } }
    if (inventory.computers.isEmpty()) {
        item {
            SupportingText("No Computers yet. Set one up to run tools and reopen retained workspaces.")
        }
    }
    items(inventory.computers, key = Computer::id) { computer ->
        ComputerCard {
            Text(computer.name, style = MaterialTheme.typography.titleMedium)
            ComputerDetails(computer)
            if (computer.id == inventory.defaultComputerId) DefaultLabel()
            FilledTonalButton(onClick = { viewModel.open(computer) }, enabled = !state.busy) { Text("View details") }
        }
    }
    if (inventory.nextCursor != null) {
        item {
            TextButton(enabled = !state.busy, onClick = viewModel::moreComputers) { Text("Load more Computers") }
        }
    }
    if (inventory.defaultComputerId != null) {
        item {
            TextButton(enabled = !state.busy, onClick = { viewModel.setDefault(null) }) { Text("Clear account default") }
        }
    }
}

private fun LazyListScope.computerOffers(
    state: ComputersState,
    onSetup: (String) -> Unit,
) {
    val inventory = state.inventory ?: return
    val offers = inventory.offers.filter { offer -> inventory.computers.none { it.offerId == offer.id } }
    if (offers.isNotEmpty()) item { SectionHeading("Available Computers") }
    items(offers, key = { "offer-${it.id}" }) { offer ->
        OfferCard(offer, "Set up ${offer.name}", !state.busy) { onSetup(offer.id) }
    }
    if (inventory.pools.isNotEmpty()) item { SectionHeading("Workspace pools") }
    items(inventory.pools, key = { "pool-${it.id}" }) { pool ->
        OfferCard(pool, "Use workspace pool", !state.busy) { onSetup(pool.id) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComputerSummary(
    computer: Computer,
    state: ComputersState,
    viewModel: ComputersViewModel,
    openRoute: (String) -> Unit,
    onConfirm: (String) -> Unit,
) {
    val default = computer.id == state.inventory?.defaultComputerId
    ComputerCard {
        ComputerDetails(computer)
        if (default) DefaultLabel()
        computer.capacityLimit?.let {
            SupportingText("Start is queued for ${it.replace('_', ' ')} capacity.")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (computer.selectable) {
                Button(onClick = { openRoute("chat/new?computerId=${encode(computer.id)}") }) { Text("Use in chat") }
                if (!default) {
                    TextButton(onClick = { viewModel.setDefault(computer.id) }, enabled = !state.busy) {
                        Text("Make account default")
                    }
                }
            }
            actions(computer).forEach { action ->
                TextButton(enabled = !state.busy && state.pending == null, onClick = { onConfirm(action) }) {
                    Text(computer.actionLabel(action))
                }
            }
        }
        ComputerPlacementDetails(computer)
    }
}

private fun LazyListScope.computerWorkspaces(
    state: ComputersState,
    computerId: String,
    openRoute: (String) -> Unit,
    viewModel: ComputersViewModel,
) {
    val page = state.workspaces ?: return
    item { SectionHeading("Workspaces") }
    if (page.workspaces.isEmpty()) item { SupportingText("Workspaces from your chats will appear here.") }
    items(page.workspaces, key = { it.id }) { workspace -> WorkspaceCard(workspace, computerId, openRoute) }
    if (page.nextCursor != null) {
        item {
            TextButton(enabled = !state.busy, onClick = viewModel::moreWorkspaces) { Text("Load more workspaces") }
        }
    }
}

private fun ComputerWorkspace.detailText(): String? {
    val queued = waitingForCapacitySince
    return when {
        recoveryReason == "writer_unconfirmed" -> "Waiting to confirm the previous workspace stopped. Its storage is reserved."
        recoveryReason == "storage_unavailable" -> "The original workspace storage needs an operator’s attention."
        queued != null -> "Queued since ${formatComputerTime(queued)}"
        status == "deleted" -> null
        storageProvisioned == false -> "Workspace storage has not been confirmed."
        durable -> "Retained storage"
        else -> null
    }
}

@Composable
private fun WorkspaceCard(
    workspace: ComputerWorkspace,
    computerId: String,
    openRoute: (String) -> Unit,
) {
    val status =
        when {
            workspace.recoveryReason != null -> "Recovery required"
            workspace.waitingForCapacitySince != null -> "Waiting for capacity"
            else -> displayName(workspace.status)
        }
    ComputerCard {
        Text(status, style = MaterialTheme.typography.titleMedium)
        workspace.detailText()?.let { SupportingText(it) }
        workspace.createdAt?.let { SupportingText("Created ${formatComputerTime(it)}") }
        workspace.finishedAt?.let { SupportingText("Finished ${formatComputerTime(it)}") }
        Detail("Workspace ID", workspace.id)
        if (workspace.canOpenDesktop) {
            FilledTonalButton(onClick = {
                openRoute("computer-desktop/${encode(workspace.id)}")
            }) { Text("Open desktop") }
        }
        if (workspace.canContinue) {
            FilledTonalButton(onClick = {
                val id = encode(requireNotNull(workspace.conversationId))
                openRoute("chat/$id?computerId=${encode(computerId)}&workspaceId=${encode(workspace.id)}")
            }) { Text("Continue in chat") }
        }
    }
}
