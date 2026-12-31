package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard
import com.gaiaframework.gaia.core.model.CodeChatTools
import com.gaiaframework.gaia.core.model.RunContent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/** Shared tool presentation for chat messages and Live task history. Values stay unmodified. */
@Composable
fun ToolInvocationDetails(item: RunContent) {
    val identity = item.toolInvocationId ?: item.contentItemId
    val pauseFollowing = LocalChatContentInteraction.current
    var expanded by remember(identity) { mutableStateOf(false) }
    GaiaCard(Modifier.fillMaxWidth()) {
        ToolDetailsHeader(item, expanded, Modifier.testTag("tool-details-$identity")) {
            pauseFollowing()
            expanded = !expanded
        }
        if (expanded) {
            HorizontalDivider()
            ToolDetailsBody(item)
        }
    }
}

private fun RunContent.toolLabel(): String {
    val function = functionName
    if (function.isNullOrBlank()) return toolId.orEmpty().ifBlank { "Tool" }
    return CodeChatTools.label(function) ?: function
}

@Composable
private fun ToolDetailsHeader(
    item: RunContent,
    expanded: Boolean,
    modifier: Modifier,
    toggle: () -> Unit,
) {
    val name = item.toolLabel()
    Row(
        modifier
            .fillMaxWidth()
            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
            .clickable(role = Role.Button, onClickLabel = if (expanded) "Hide details" else "Show details", onClick = toggle)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )
            item.status?.let {
                Text(
                    it.replace('_', ' ').replaceFirstChar(Char::uppercase),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
    }
}

@Composable
private fun ToolDetailsBody(item: RunContent) {
    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item.displayArguments?.let { ToolValue("Input", it) }
        item.displayResult?.let { ToolValue("Result", it) }
        item.pendingApproval?.let {
            Text(it.summary, color = MaterialTheme.colorScheme.tertiary)
            ApprovalPreview(it)
        }
        if (item.displayArguments == null && item.displayResult == null && item.pendingApproval == null) {
            Text(stringResource(R.string.gaia_ui_no_additional_details), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ToolValue(
    label: String,
    value: JsonElement,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        val formatted = remember(value) { toolDetailsJson.encodeToString(JsonElement.serializer(), value) }
        SelectionContainer {
            Text(formatted, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
    }
}

private val toolDetailsJson = Json { prettyPrint = true }
