package com.gaiaframework.gaia.feature.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun AppointmentDialog(
    picker: AppointmentPicker,
    draft: Draft,
) {
    val selection by picker.state.collectAsStateWithLifecycle()
    DisposableEffect(picker) { onDispose { picker.dismiss() } }
    val current = selection ?: return
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = picker::dismiss,
        title = { Text("Next 7 days") },
        text = { CalendarResults(current, picker, draft) },
        confirmButton = { TextButton(picker::dismiss) { Text("Close") } },
    )
}

@Composable
private fun CalendarResults(
    result: CalendarResult,
    picker: AppointmentPicker,
    draft: Draft,
) {
    val page = result.choices
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Supporting("Only the event reference and time enter your plan.") }
        when {
            result.failed ->
                item {
                    Supporting("Calendar unavailable. Check your connection and selected calendars in Insights.")
                    TextButton(picker::open) { Text("Try again") }
                }
            page == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else -> {
                if (page.items.isEmpty()) item { Text("No upcoming appointments available.") }
                items(page.items, key = { it.label }) { choice ->
                    val added = choice.label in draft.steps
                    OutlinedButton({ picker.select(choice) }, enabled = !added, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(choice.title.ifBlank { "Appointment" }, style = MaterialTheme.typography.titleSmall)
                            Supporting(choice.startsAt.localTime() + if (added) " · Added" else "")
                        }
                    }
                }
                if (page.incomplete) item { Supporting("Some events are unavailable. Check your connected calendars.") }
            }
        }
    }
}
