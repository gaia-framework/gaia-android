package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.dailyInvestigationRange

@Composable
internal fun InvestigationLimit(
    limit: Int,
    enabled: Boolean,
    save: (Int) -> Unit,
) {
    var expanded by remember(limit) { mutableStateOf(false) }
    Box {
        OutlinedButton({ expanded = true }, enabled = enabled) {
            Text("Daily investigation limit · $limit")
        }
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            dailyInvestigationRange.forEach { count ->
                DropdownMenuItem(
                    text = { Text(if (count == 1) "1 check per day" else "$count checks per day") },
                    onClick = {
                        expanded = false
                        if (count != limit) save(count)
                    },
                    modifier = Modifier.semantics { selected = count == limit },
                )
            }
        }
    }
    Text(
        "Limits extra comparisons with earlier passing GitHub checks across your account in any rolling 24-hour period. " +
            "Set to 0 to turn off these comparisons. Other milestone checks continue. Changing this limit grants no new access.",
        Modifier.padding(bottom = 8.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
