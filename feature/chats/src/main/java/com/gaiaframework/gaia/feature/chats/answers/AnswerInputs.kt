package com.gaiaframework.gaia.feature.chats.answers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
internal fun InputBlock(
    node: Block,
    original: Block,
    change: (String) -> Unit,
) {
    val value = node.value
    when (node.kind) {
        "slider" -> AnswerSlider(node, sliderSpec(original.value), change)
        "input" -> OutlinedTextField(value, change, Modifier.fillMaxWidth(), label = { Text(node.label) })
        "date" -> DateField(node.label, value, change)
        "options", "select" -> Options(node, change)
        "checkbox" -> ToggleRow(node.label, "", value == "true") { change(it.toString()) }
        "checklist" -> Checklist(node, change)
    }
}

@Composable
private fun AnswerSlider(
    node: Block,
    spec: SliderSpec,
    change: (String) -> Unit,
) {
    val amount = node.value.toDoubleOrNull() ?: spec.initial
    Label(node.label)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(node.value, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        if (spec.materialSteps == 0) {
            val previous = spec.adjacent(amount, increase = false)
            val next = spec.adjacent(amount, increase = true)
            IconButton({ previous?.let(change) }, enabled = previous != null) {
                Icon(Icons.Outlined.Remove, "Decrease " + node.label)
            }
            IconButton({ next?.let(change) }, enabled = next != null) {
                Icon(Icons.Outlined.Add, "Increase " + node.label)
            }
        }
    }
    Slider(
        value = ((amount - spec.min) / (spec.max - spec.min)).toFloat().coerceIn(0f, 1f),
        onValueChange = { change(spec.fromFraction(it)) },
        steps = spec.materialSteps,
        modifier =
            Modifier.semantics {
                contentDescription = node.label
                stateDescription = node.value
            },
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Hint(spec.min.display())
        Hint(spec.max.display())
    }
}

@Composable
private fun Options(
    node: Block,
    change: (String) -> Unit,
) {
    val selected = node.items.indexOfFirst { it.value == node.value }
    if (node.kind == "select") {
        GaiaChoicePicker(
            label = node.label,
            selected = selected.toString(),
            choices = node.items.mapIndexed { i, item -> GaiaChoice(i.toString(), item.label) },
        ) { index -> node.items.getOrNull(index.toInt())?.let { change(it.value) } }
        Hint(
            node.items
                .getOrNull(selected)
                ?.detail
                .orEmpty(),
        )
    } else {
        Label(node.label)
        Column(Modifier.selectableGroup()) {
            node.items.forEachIndexed { i, item ->
                val checked = selected == i
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(checked, role = Role.RadioButton) { change(item.value) }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(checked, null)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(item.label)
                        if (item.value !in item.label && item.value !in item.detail) Hint(item.value)
                        Hint(item.detail)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ToggleRow(
    label: String,
    detail: String,
    checked: Boolean,
    toggle: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(checked, role = Role.Checkbox, onValueChange = toggle)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, null)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(label)
            Hint(detail)
        }
    }
}

@Composable
private fun Checklist(
    node: Block,
    change: (String) -> Unit,
) {
    val bits = node.value.padEnd(node.items.size, '0')
    val count = bits.count { it == '1' }
    Label(node.label)
    FlowRow(
        Modifier.fillMaxWidth(),
        itemVerticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Hint("$count of " + node.items.size + " done")
        TextButton({ change("0".repeat(bits.length)) }, enabled = count > 0) { Text("Reset checklist") }
    }
    LinearProgressIndicator({ count.toFloat() / bits.length }, Modifier.fillMaxWidth())
    node.items.forEachIndexed { i, item ->
        ToggleRow(item.label, item.detail, bits[i] == '1') { change(bits.replaceRange(i, i + 1, if (it) "1" else "0")) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateField(
    label: String,
    value: String,
    change: (String) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    Label(label)
    OutlinedButton({ picking = true }, Modifier.semantics { contentDescription = label.ifBlank { "Date" } }) {
        Text(value.ifBlank { "Choose date" })
    }
    if (picking) {
        val initial = runCatching { LocalDate.parse(value) }.getOrNull()?.takeIf { it.year in 1900..2100 }
        val state = rememberDatePickerState(initialSelectedDateMillis = initial?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { change(LocalDate.ofEpochDay(Math.floorDiv(it, 86400000L)).toString()) }
                    picking = false
                }, enabled = state.selectedDateMillis != null) { Text("Choose date") }
            },
            dismissButton = { TextButton({ picking = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}
