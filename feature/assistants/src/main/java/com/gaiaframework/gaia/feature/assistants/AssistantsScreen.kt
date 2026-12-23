package com.gaiaframework.gaia.feature.assistants

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.model.Assistant
import com.gaiaframework.gaia.core.model.TeamChoice
import com.gaiaframework.gaia.core.ui.GaiaCatalogCard
import com.gaiaframework.gaia.core.ui.GaiaCatalogGrid
import com.gaiaframework.gaia.core.ui.GaiaCatalogSearch
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import com.gaiaframework.gaia.core.ui.TeamDelegationSettings
import com.gaiaframework.gaia.core.ui.TeamOptions

@Composable
fun AssistantsScreen(
    onAction: (String) -> Unit,
    viewModel: AssistantsViewModel = hiltViewModel(),
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    var deleteTarget by remember { mutableStateOf<Assistant?>(null) }
    LaunchedEffect(state.chatAssistantId) {
        state.chatAssistantId?.let { id ->
            onAction("chat/new?assistantId=$id")
            viewModel.onAction(AssistantsAction.ConsumeChatLaunch)
        }
    }
    val showingDetail = state.draft != null || state.selected != null
    BackHandler(enabled = showingDetail) { if (!state.busy) viewModel.onAction(AssistantsAction.CloseDetail) }
    GaiaCatalogGrid(showingDetail = showingDetail) {
        assistantsContent(state, viewModel::onAction, onDelete = { deleteTarget = it }, openRoute = onAction)
    }
    deleteTarget?.let { assistant ->
        DeleteAssistantDialog(
            assistant,
            onDismiss = { deleteTarget = null },
            onDelete = {
                viewModel.onAction(AssistantsAction.Delete(assistant.id))
                deleteTarget = null
            },
        )
    }
}

@Composable
private fun AssistantsHeader(
    state: AssistantsUiState,
    onAction: (AssistantsAction) -> Unit,
) {
    Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GaiaHeading(stringResource(R.string.gaia_assistants_assistants), Modifier.weight(1f))
            Button(onClick = { onAction(AssistantsAction.New) }) { Text(stringResource(R.string.gaia_assistants_new)) }
        }
        if (state.loading || state.busy) CircularProgressIndicator(modifier = Modifier.padding(top = 12.dp))
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (state.selected == null && state.draft == null) {
            GaiaCatalogSearch(
                query = state.query,
                label = stringResource(R.string.gaia_assistants_search),
                refreshing = state.loading || state.busy,
                onQueryChanged = { onAction(AssistantsAction.Search(it)) },
                onRefresh = { onAction(AssistantsAction.Refresh) },
            )
        }
    }
}

private fun LazyGridScope.assistantsContent(
    state: AssistantsUiState,
    onAction: (AssistantsAction) -> Unit,
    onDelete: (Assistant) -> Unit,
    openRoute: (String) -> Unit,
) {
    item(span = { GridItemSpan(maxLineSpan) }) { AssistantsHeader(state, onAction) }
    state.draft?.let { draft -> item(span = { GridItemSpan(maxLineSpan) }) { AssistantEditor(draft, state, onAction) } }
    state.selected?.let { assistant ->
        item(span = { GridItemSpan(maxLineSpan) }) {
            AssistantDetail(assistant, state, onAction, openRoute, onDelete = { onDelete(assistant) })
        }
    }
    if (state.draft == null && state.selected == null) {
        assistantResults(state, onAction)
    }
}

private fun LazyGridScope.assistantResults(
    state: AssistantsUiState,
    onAction: (AssistantsAction) -> Unit,
) {
    if (!state.loading && state.error == null && state.items.isEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) { AssistantsEmptyState() }
    } else if (!state.loading && state.error == null && state.filteredItems.isEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(stringResource(R.string.gaia_assistants_no_matches), modifier = Modifier.padding(horizontal = 20.dp))
        }
    } else {
        items(state.filteredItems, key = Assistant::id) { assistant ->
            AssistantRow(assistant, onSelect = { onAction(AssistantsAction.Select(assistant.id)) })
        }
    }
}

@Composable
private fun AssistantsEmptyState() {
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.gaia_assistants_no_assistants_yet), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.gaia_assistants_empty_description), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AssistantRow(
    assistant: Assistant,
    onSelect: () -> Unit,
) {
    val count = assistant.tools.orEmpty().size
    GaiaCatalogCard(
        name = assistant.name,
        description = assistant.description ?: assistant.model.orEmpty(),
        icon = Icons.Outlined.AutoAwesome,
        metadata = if (count > 0) stringResource(R.string.gaia_assistants_tools_value, count) else null,
        onSelect = onSelect,
    )
}

@Composable
private fun AssistantDetail(
    assistant: Assistant,
    state: AssistantsUiState,
    onAction: (AssistantsAction) -> Unit,
    openRoute: (String) -> Unit,
    onDelete: () -> Unit,
) {
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GaiaIconButton(stringResource(R.string.gaia_assistants_back_to_assistants), Icons.AutoMirrored.Outlined.ArrowBack, {
                    onAction(AssistantsAction.CloseDetail)
                })
                Text(
                    assistant.name,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
            }
            assistant.description?.takeIf { it.isNotBlank() }?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(
                stringResource(R.string.gaia_assistants_model_value, assistant.model.orEmpty()),
                style = MaterialTheme.typography.labelLarge,
            )
            assistant.instructions?.takeIf { it.isNotBlank() }?.let { Text(it) }
            AssistantDelegationOption(assistant.delegationEnabled, assistant.agentTeam, state, onAction) { enabled, team ->
                onAction(AssistantsAction.SetDelegation(enabled, team))
            }
            if (!assistant.tools.isNullOrEmpty()) {
                Text(stringResource(R.string.gaia_assistants_tools_value_2, assistant.tools.orEmpty().joinToString()))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(
                    onClick = { onAction(AssistantsAction.StartChat(assistant.id)) },
                ) { Text(stringResource(R.string.gaia_assistants_start_chat)) }
                TextButton(onClick = { openRoute("identity/${assistant.id}") }) { Text("View identity") }
                TextButton(onClick = { openRoute("insights-assistant/${assistant.id}") }) { Text("Insights") }
                GaiaIconButton(stringResource(R.string.gaia_assistants_delete_assistant), Icons.Outlined.DeleteOutline, onDelete)
            }
        }
    }
}

@Composable
private fun DeleteAssistantDialog(
    assistant: Assistant,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(R.string.gaia_assistants_delete_value, assistant.name)) },
        text = { Text(stringResource(R.string.gaia_assistants_this_assistant_will_be_permanently_removed)) },
        confirmButton = {
            TextButton(
                onClick = onDelete,
            ) { Text(stringResource(R.string.gaia_assistants_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_assistants_cancel)) } },
    )
}

@Composable
internal fun AssistantDelegationOption(
    enabled: Boolean,
    team: TeamChoice?,
    state: AssistantsUiState,
    onAction: (AssistantsAction) -> Unit,
    onChanged: (Boolean, TeamChoice?) -> Unit,
) {
    val editable = !state.busy
    if (state.teams.available || team != null) {
        androidx.compose.runtime.key(state.selected?.id) {
            TeamDelegationSettings(
                TeamOptions(
                    state.teams,
                    state.items,
                    enabled,
                    team,
                    editable,
                    models = state.catalog.chatModels,
                    requestModels = { onAction(AssistantsAction.RetryCatalog) },
                ),
                onChange = { onAction(AssistantsAction.ChangeTeam(it)) },
                onSelect = onChanged,
            )
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Allow delegation", modifier = Modifier.weight(1f))
        androidx.compose.material3.Switch(
            modifier = Modifier.semantics { contentDescription = "Allow delegation" },
            checked = enabled,
            enabled = editable,
            onCheckedChange = { onChanged(it, null) },
        )
    }
}
