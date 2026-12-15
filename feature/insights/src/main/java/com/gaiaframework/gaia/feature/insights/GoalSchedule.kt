package com.gaiaframework.gaia.feature.insights

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.gaiaframework.gaia.core.model.insights.milestoneMinutes
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

internal fun LocalDateTime.toTarget(
    zone: ZoneId,
    original: String?,
): String? {
    // Preserve an existing instant even when its local time occurs twice during the fall clock change.
    if (original?.instant()?.atZone(zone)?.toLocalDateTime() == this) return original
    return zone.rules
        .getValidOffsets(this)
        .singleOrNull()
        ?.let { toInstant(it).toString() }
}

@Composable
internal fun GoalTarget(
    time: LocalDateTime?,
    target: String?,
    zone: ZoneId,
    change: (LocalDateTime?) -> Unit,
) {
    Text("Milestone planning", style = MaterialTheme.typography.titleSmall)
    Text("Enter the target in $zone (Insights time zone).", style = MaterialTheme.typography.labelLarge)
    Text(
        "With planning on, GAIA works backward from your target or a linked deadline. Put milestones in the order you’ll do them.",
        style = MaterialTheme.typography.bodyMedium,
    )
    if (time == null) {
        OutlinedButton({ change(LocalDate.now(zone).plusWeeks(1).atTime(17, 0)) }) { Text("Set a target") }
        return
    }
    if (target == null) {
        Text("Choose another time. The clock changes here in $zone.", color = MaterialTheme.colorScheme.error)
    } else {
        Text("Target · ${target.instant()?.inZone(zone)} ($zone)", style = MaterialTheme.typography.labelLarge)
        val device = ZoneId.systemDefault()
        if (zone.rules != device.rules) {
            Text("On this device · ${target.instant()?.inZone(device)} ($device)", style = MaterialTheme.typography.bodySmall)
        }
    }
    DateTimeFields(time) { change(it.withSecond(0).withNano(0)) }
    TextButton({ change(null) }) { Text("Remove target") }
}

@Composable
internal fun MilestoneEstimate(
    index: Int,
    minutes: Int?,
    change: (Int?) -> Unit,
) {
    val invalid = minutes != null && minutes !in milestoneMinutes
    OutlinedTextField(
        value = minutes?.toString().orEmpty(),
        onValueChange = { if (it.length <= 4 && it.all(Char::isDigit)) change(it.toIntOrNull()) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Milestone ${index + 1} · minutes") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = invalid,
        supportingText = { Text(if (invalid) "Enter 1–4,800 minutes." else "Optional effort estimate") },
    )
}
