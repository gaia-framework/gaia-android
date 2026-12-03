package com.gaiaframework.gaia.feature.computers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.computers.Computer

@Composable
internal fun ComputerSetupDialog(
    option: String,
    state: ComputersState,
    onDismiss: () -> Unit,
    onCreate: (String, String?) -> Unit,
) {
    val offer = state.inventory?.offers.orEmpty().firstOrNull { it.id == option }
    val pool = state.inventory?.pools.orEmpty().firstOrNull { it.id == option }
    var name by rememberSaveable(option) { mutableStateOf(offer?.name ?: pool?.name.orEmpty()) }
    var profile by rememberSaveable(option) { mutableStateOf(option) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(offer?.let { "Set up ${it.name}" } ?: "Add Computer") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                offer?.costEstimate?.let { SupportingText(it) }
                if (offer == null) {
                    OutlinedTextField(
                        name, { name = it.take(80) }, label = { Text("Name") }, singleLine = true,
                    )
                }
                if (option.isEmpty()) {
                    ExecutionProfilePicker(state.inventory?.executionProfiles.orEmpty(), profile) { profile = it }
                }
            }
        },
        confirmButton = {
            Button(enabled = name.isNotBlank(), onClick = {
                onCreate(name, profile.ifEmpty { null })
            }) { Text(if (offer == null) "Create" else "Set up") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExecutionProfilePicker(profiles: List<String>, selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val defaultLabel = "Installation default"

    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected.ifEmpty { defaultLabel },
            onValueChange = {},
            label = { Text("Execution profile") },
            readOnly = true,
            singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (id in listOf("") + profiles) {
                DropdownMenuItem(
                    text = { Text(id.ifEmpty { defaultLabel }) },
                    onClick = {
                        onSelect(id)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
internal fun ComputerActionDialog(computer: Computer, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val label = computer.actionLabel(action)
    val cancelStart = computer.canCancelStart && action == "stop"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (cancelStart) "Cancel start for ${computer.name}?" else "$label ${computer.name}?") },
        text = if (cancelStart) {
            { Text("Withdraw the queued start before Azure provisions a VM.") }
        } else if (action == "stop" && computer.location != null) {
            { Text("Azure stops compute. Your retained files stay on the disk.") }
        } else {
            null
        },
        confirmButton = { Button(onClick = onConfirm) { Text(label) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (cancelStart) "Keep waiting" else "Cancel") } },
    )
}
