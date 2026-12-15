package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.InsightTimeZones
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal val InsightsUiState.zoneName get() = continuity?.timeZone ?: settings?.preferences?.timeZone.orEmpty()

internal fun matchingZones(query: String): List<String> {
    val search = query.trim().replace(' ', '_')
    val sorted = listOf("UTC", "GMT") + (InsightTimeZones.names - setOf("UTC", "GMT"))
    return sorted.filter { it.contains(search, ignoreCase = true) }
}

private val clock = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

@Composable
internal fun InsightZonePicker(
    name: String,
    enabled: Boolean,
    change: (String) -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    val device = ZoneId.systemDefault()
    val zone = InsightTimeZones.resolve(name)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Time zone", style = MaterialTheme.typography.titleSmall)
        OutlinedButton({ choosing = true }, Modifier.fillMaxWidth(), enabled = enabled) {
            Text(name.ifBlank { "Choose a time zone" }, Modifier.weight(1f))
            Icon(Icons.Outlined.ArrowDropDown, "Choose time zone")
        }
        ZonePreview(zone, device)
        if (InsightTimeZones.resolve(device.id) != null) {
            TextButton({ change(device.id) }, enabled = enabled && device.id != name) { Text("Use device time zone") }
        }
        Text(
            "Applies to all goals, quiet hours and scheduled briefings. The saved zone stays fixed when you travel.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (choosing) {
        ZoneSearch(name, { choosing = false }) {
            choosing = false
            change(it)
        }
    }
}

@Composable
private fun ZonePreview(
    zone: ZoneId?,
    device: ZoneId,
) {
    if (zone == null) {
        Text("Unsupported time zone. Choose a named zone or UTC.", color = MaterialTheme.colorScheme.error)
        return
    }
    val now by produceState(Instant.now()) {
        while (true) {
            delay(60_000 - value.toEpochMilli() % 60_000)
            value = Instant.now()
        }
    }
    Text("Local time · ${now.inZone(zone)}", style = MaterialTheme.typography.bodyMedium)
    if (zone.rules != device.rules) {
        Text(
            "Your device uses $device · ${now.inZone(device)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun ZoneSearch(
    selected: String,
    close: () -> Unit,
    choose: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val options = remember(query) { matchingZones(query) }
    val now = remember { Instant.now() }
    ReviewDialog("Choose time zone", close, { TextButton(close) { Text("Cancel") } }) {
        item {
            OutlinedTextField(
                query,
                { query = it },
                Modifier.fillMaxWidth(),
                singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                label = { Text("Search time zones") },
                placeholder = { Text("City, region or UTC") },
            )
            if (options.isEmpty()) Text("No matching zone. Try a city or UTC.")
        }
        items(options, key = { it }) { option ->
            val active = option == selected
            Row(
                Modifier.fillMaxWidth().selectable(active, role = Role.RadioButton) { choose(option) }.padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RadioButton(active, null)
                Text(option, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(clock.format(now.atZone(ZoneId.of(option))), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
