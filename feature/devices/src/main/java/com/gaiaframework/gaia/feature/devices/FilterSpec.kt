package com.gaiaframework.gaia.feature.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

internal data class FilterSpec(
    val values: List<String>,
    val labels: List<String>,
)

@Composable
internal fun FilterFields(
    spec: FilterSpec,
    onChanged: (List<String>) -> Unit,
    onApply: () -> Unit,
) {
    var expanded by rememberSaveable(spec.labels) { mutableStateOf(false) }
    val count = spec.values.count { it.isNotBlank() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { expanded = !expanded }) {
            Text(
                if (expanded) {
                    "Hide filters"
                } else if (count > 0) {
                    "Filters ($count)"
                } else {
                    "Filters"
                },
            )
        }
        if (expanded) {
            spec.values.forEachIndexed { index, value ->
                OutlinedTextField(
                    value = value,
                    onValueChange = { updated -> onChanged(spec.values.updated(index, updated)) },
                    label = { Text(spec.labels.getOrElse(index) { "Filter" }) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        if (count > 0) {
            TextButton(onClick = {
                onChanged(spec.values.map { "" })
                expanded = false
                onApply()
            }) { Text(stringResource(R.string.gaia_devices_clear_filters)) }
        }
        if (expanded) {
            OutlinedButton(onClick = {
                expanded = false
                onApply()
            }) { Text(stringResource(R.string.gaia_devices_apply_filters)) }
        }
    }
}

private fun List<String>.updated(
    index: Int,
    value: String,
): List<String> =
    mapIndexed { itemIndex, item ->
        if (itemIndex == index) value else item
    }
