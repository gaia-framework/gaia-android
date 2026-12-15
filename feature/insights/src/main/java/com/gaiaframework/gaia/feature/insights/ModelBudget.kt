package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.insights.InsightPreferences

@Composable
internal fun ModelBudget(
    prefs: InsightPreferences,
    ceiling: Int,
    enabled: Boolean,
    available: Boolean,
    save: (InsightPreferences) -> Unit,
) {
    val current = (prefs.dailyModelLimit ?: ceiling).coerceIn(0, ceiling)
    var input by remember(prefs.dailyModelLimit, ceiling) { mutableStateOf(current.toString()) }
    val maximum = if (available) ceiling else current
    val proposed = input.toIntOrNull()?.takeIf { it in 0..maximum }
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("Insights model budget")
        Text(
            "Zero blocks Insights model requests, including semantic searches. Your regular chats are unaffected.",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled && maximum > 0,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            label = { Text("Daily model requests") },
            isError = proposed == null,
            supportingText = { Text(if (maximum == 0) "Requests are off." else "Enter a whole number from 0 to $maximum.") },
        )
        Button({ save(prefs.copy(dailyModelLimit = proposed)) }, enabled = enabled && proposed != null && proposed != current) {
            Text("Save model limit")
        }
    }
}
