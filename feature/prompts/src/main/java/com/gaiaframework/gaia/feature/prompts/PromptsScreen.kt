package com.gaiaframework.gaia.feature.prompts

import android.net.Uri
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
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.designsystem.GaiaHeading
import com.gaiaframework.gaia.core.model.Prompt
import com.gaiaframework.gaia.core.ui.GaiaCatalogCard
import com.gaiaframework.gaia.core.ui.GaiaCatalogGrid
import com.gaiaframework.gaia.core.ui.GaiaCatalogSearch
import com.gaiaframework.gaia.core.ui.GaiaExpandableTextField
import com.gaiaframework.gaia.core.ui.GaiaIconButton

@Composable
fun PromptsScreen(
    onAction: (String) -> Unit,
    viewModel: PromptsViewModel = hiltViewModel(),
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    var deleteTarget by remember { mutableStateOf<Prompt?>(null) }
    LaunchedEffect(state.chatPrompt) {
        state.chatPrompt?.let { prompt ->
            onAction("chat/new?prompt=${Uri.encode(prompt)}")
            viewModel.onAction(PromptsAction.ConsumeChatLaunch)
        }
    }
    val showingDetail = state.draft != null || state.selected != null
    BackHandler(enabled = showingDetail) { if (!state.busy) viewModel.onAction(PromptsAction.Close) }
    GaiaCatalogGrid(showingDetail = showingDetail) {
        promptsContent(state, viewModel::onAction, onDelete = { deleteTarget = it })
    }
    deleteTarget?.let { prompt ->
        DeletePromptDialog(
            prompt,
            onDismiss = { deleteTarget = null },
            onDelete = {
                viewModel.onAction(PromptsAction.Delete(prompt.id))
                deleteTarget = null
            },
        )
    }
}

@Composable
private fun PromptsHeader(
    state: PromptsUiState,
    onAction: (PromptsAction) -> Unit,
) {
    Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GaiaHeading(stringResource(R.string.gaia_prompts_prompts), Modifier.weight(1f))
            Button(onClick = { onAction(PromptsAction.New) }) { Text(stringResource(R.string.gaia_prompts_new)) }
        }
        if (state.loading || state.busy) CircularProgressIndicator(modifier = Modifier.padding(top = 12.dp))
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (state.selected == null && state.draft == null) {
            GaiaCatalogSearch(
                query = state.query,
                label = stringResource(R.string.gaia_prompts_search),
                refreshing = state.loading || state.busy,
                onQueryChanged = { onAction(PromptsAction.Search(it)) },
                onRefresh = { onAction(PromptsAction.Refresh) },
            )
        }
    }
}

private fun LazyGridScope.promptsContent(
    state: PromptsUiState,
    onAction: (PromptsAction) -> Unit,
    onDelete: (Prompt) -> Unit,
) {
    item(span = { GridItemSpan(maxLineSpan) }) { PromptsHeader(state, onAction) }
    state.draft?.let { draft -> item(span = { GridItemSpan(maxLineSpan) }) { PromptEditor(draft, state.busy, onAction) } }
    state.selected?.let { prompt ->
        item(span = { GridItemSpan(maxLineSpan) }) {
            val fillValues = state.fillValues
            if (fillValues == null) {
                PromptDetail(prompt, onAction, onDelete = { onDelete(prompt) })
            } else {
                PromptFill(prompt, fillValues, onAction)
            }
        }
    }
    if (state.draft == null && state.selected == null) {
        promptResults(state, onAction)
    }
}

private fun LazyGridScope.promptResults(
    state: PromptsUiState,
    onAction: (PromptsAction) -> Unit,
) {
    if (!state.loading && state.error == null && state.items.isEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) { PromptsEmptyState() }
    } else if (!state.loading && state.error == null && state.filteredItems.isEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(stringResource(R.string.gaia_prompts_no_matches), modifier = Modifier.padding(horizontal = 20.dp))
        }
    } else {
        items(state.filteredItems, key = Prompt::id) { prompt ->
            PromptRow(prompt, onSelect = { onAction(PromptsAction.Select(prompt)) })
        }
    }
}

@Composable
private fun PromptsEmptyState() {
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.gaia_prompts_no_prompts_yet), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.gaia_prompts_empty_description), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PromptRow(
    prompt: Prompt,
    onSelect: () -> Unit,
) {
    val count = prompt.variables.size
    GaiaCatalogCard(
        name = prompt.name,
        description = prompt.description ?: prompt.template.orEmpty(),
        icon = Icons.Outlined.Description,
        metadata = if (count > 0) stringResource(R.string.gaia_prompts_variables_value, count) else null,
        onSelect = onSelect,
    )
}

@Composable
private fun PromptDetail(
    prompt: Prompt,
    onAction: (PromptsAction) -> Unit,
    onDelete: () -> Unit,
) {
    PromptCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GaiaIconButton(stringResource(R.string.gaia_prompts_back_to_prompts), Icons.AutoMirrored.Outlined.ArrowBack, {
                onAction(PromptsAction.Close)
            })
            Text(
                prompt.name,
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
        }
        prompt.description?.takeIf { it.isNotBlank() }?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        prompt.template?.takeIf { it.isNotBlank() }?.let { Text(it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = { onAction(PromptsAction.Fill(prompt)) }) { Text(stringResource(R.string.gaia_prompts_fill_and_run)) }
            GaiaIconButton(stringResource(R.string.gaia_prompts_edit_prompt), Icons.Outlined.Edit, { onAction(PromptsAction.Edit(prompt)) })
            GaiaIconButton(stringResource(R.string.gaia_prompts_delete_prompt), Icons.Outlined.DeleteOutline, onDelete)
        }
    }
}

@Composable
private fun PromptEditor(
    draft: PromptDraft,
    busy: Boolean,
    onAction: (PromptsAction) -> Unit,
) {
    PromptCard {
        Text(
            if (draft.id ==
                null
            ) {
                stringResource(R.string.gaia_prompts_create_prompt)
            } else {
                stringResource(R.string.gaia_prompts_edit_prompt)
            },
            style = MaterialTheme.typography.headlineSmall,
        )
        PromptField("Name", draft.name, enabled = !busy) { onAction(PromptsAction.UpdateDraft(draft.copy(name = it))) }
        GaiaExpandableTextField(
            draft.description,
            { onAction(PromptsAction.UpdateDraft(draft.copy(description = it))) },
            label = stringResource(R.string.gaia_prompts_description),
            enabled = !busy,
        )
        GaiaExpandableTextField(
            draft.template,
            { onAction(PromptsAction.UpdateDraft(draft.copy(template = it))) },
            label = stringResource(R.string.gaia_prompts_template_field),
            enabled = !busy,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(enabled = !busy, onClick = { onAction(PromptsAction.Save) }) { Text(stringResource(R.string.gaia_prompts_save)) }
            TextButton(enabled = !busy, onClick = { onAction(PromptsAction.Close) }) { Text(stringResource(R.string.gaia_prompts_cancel)) }
        }
    }
}

@Composable
private fun PromptFill(
    prompt: Prompt,
    values: Map<String, String>,
    onAction: (PromptsAction) -> Unit,
) {
    PromptCard {
        Text(stringResource(R.string.gaia_prompts_fill_value, prompt.name), style = MaterialTheme.typography.headlineSmall)
        prompt.variables.forEach { variable ->
            GaiaExpandableTextField(
                values[variable].orEmpty(),
                { onAction(PromptsAction.SetVariable(variable, it)) },
                label = variable,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = { onAction(PromptsAction.Run) }) { Text(stringResource(R.string.gaia_prompts_run_in_chat)) }
            TextButton(onClick = { onAction(PromptsAction.Close) }) { Text(stringResource(R.string.gaia_prompts_cancel)) }
        }
    }
}

@Composable
private fun PromptCard(content: @Composable () -> Unit) {
    GaiaCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

@Composable
private fun PromptField(
    label: String,
    value: String,
    enabled: Boolean = true,
    onValue: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun DeletePromptDialog(
    prompt: Prompt,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(R.string.gaia_prompts_delete_value, prompt.name)) },
        text = { Text(stringResource(R.string.gaia_prompts_this_reusable_prompt_will_be_permanently_removed)) },
        confirmButton = {
            TextButton(onClick = onDelete) { Text(stringResource(R.string.gaia_prompts_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.gaia_prompts_cancel)) } },
    )
}
