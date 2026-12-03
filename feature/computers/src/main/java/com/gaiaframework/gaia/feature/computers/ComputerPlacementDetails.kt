package com.gaiaframework.gaia.feature.computers

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.model.computers.Computer
import java.text.DateFormat
import java.time.Instant
import java.util.Date

@Composable
internal fun ComputerPlacementDetails(computer: Computer) {
    var expanded by rememberSaveable(computer.id) { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide technical details" else "Show technical details")
    }
    if (!expanded) return

    Detail("Computer ID", computer.id)
    Detail("Execution profile", computer.profileId)
    Detail("Provider", computer.provider)
    Detail("Profile revision", computer.profileRevision)
    Detail("Computer revision", computer.revision?.toString())
    Detail("Assignment generation", computer.assignmentGeneration?.toString())
    Detail("Last updated", computer.updatedAt?.let(::formatComputerTime))
}

internal fun formatComputerTime(value: String): String =
    runCatching { DateFormat.getDateTimeInstance().format(Date.from(Instant.parse(value))) }.getOrDefault(value)

@Composable
internal fun Detail(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SelectionContainer { Text(value, style = MaterialTheme.typography.bodyMedium) }
    }
}
