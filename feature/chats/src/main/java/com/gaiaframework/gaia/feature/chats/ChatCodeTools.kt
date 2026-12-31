package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.code.CodeCapabilities
import com.gaiaframework.gaia.core.model.ImageToolPolicy

private val CodeCapabilities.offersDrafts get() = chatDelegation && canCreate
private val CodeCapabilities.offersTools get() = offersDrafts || chatTasks
private val ChatCodeState.showTools get() = form == null && tasks.isEmpty()

@Composable
internal fun ChatToolOptions(
    chat: ChatsUiState,
    state: ChatCodeState,
    caps: CodeCapabilities,
    controller: ChatCodeController,
) {
    if (!caps.offersTools) return
    val offered = ImageToolPolicy.tools(chat.imageCatalog, chat.selectedModel, codeTools.toList(), false)
    val selected = state.tools(chat.selectedToolFunctions)
    val tools = caps.taskTools
    val managing = tools.any { it in selected }
    val suggesting = DRAFT_TOOL in selected
    var expanded by remember(state.origin) { mutableStateOf(state.showTools) }
    HorizontalDivider()
    ToolsHeader(expanded, listOf(managing, suggesting).count { it }) { expanded = !expanded }
    if (expanded) {
        if (caps.offersDrafts) {
            ToolSwitch(
                "Suggest coding tasks",
                "Prepare drafts for you to review.",
                suggesting,
                DRAFT_TOOL in offered,
                controller::suggestions,
            )
        }
        if (caps.chatTasks) {
            ToolSwitch(
                "Manage tasks in chat",
                "Find repositories, start, continue or stop tasks, and read results.",
                managing,
                tools.any(offered::contains),
            ) {
                controller.actions(it, tools)
            }
        }
        if (offered.isEmpty()) CodeCaption("Choose a model with tool support and check the server’s tool settings.")
    }
    if (caps.chatTasks && (expanded || managing)) PolicyNotice(caps.chatTaskPolicy)
}

@Composable
private fun ToolsHeader(
    expanded: Boolean,
    enabled: Int,
    toggle: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
            .clickable(role = Role.Button, onClick = toggle),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Tools for this chat", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        CodeCaption(if (enabled == 0) "Off" else "$enabled on")
        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
    }
}

@Composable
private fun PolicyNotice(policy: String?) {
    when (policy) {
        "automatic" ->
            Text(
                "When enabled, GAIA can start, continue or stop tasks without asking again.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        "confirm" -> CodeCaption("You’ll confirm each start, continuation or stop.")
    }
}

@Composable
private fun ToolSwitch(
    label: String,
    detail: String,
    checked: Boolean,
    offered: Boolean,
    change: (Boolean) -> Unit,
) {
    val enabled = offered || checked
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = change)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            CodeCaption(detail)
        }
        Switch(checked, onCheckedChange = null, enabled = enabled)
    }
}
