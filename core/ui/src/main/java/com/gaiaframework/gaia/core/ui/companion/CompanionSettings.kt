package com.gaiaframework.gaia.core.ui.companion

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.BackgroundCompanion
import com.gaiaframework.gaia.core.model.ChatCompanion
import com.gaiaframework.gaia.core.model.CompanionPreferences
import com.gaiaframework.gaia.core.model.CompanionStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompanionSettings() {
    val controller = LocalCompanion.current ?: return
    val prefs = controller.preferences
    var open by rememberSaveable { mutableStateOf(false) }
    Surface(
        onClick = { if (controller.unavailable) controller.load() else open = true },
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text("AI Companion", style = MaterialTheme.typography.titleMedium)
                Hint(
                    when {
                        controller.unavailable -> "Couldn’t load preferences. Tap to retry."
                        prefs == null -> "Loading preferences…"
                        !prefs.enabled -> "Off"
                        else -> "Voice calls, text chats and background tasks"
                    },
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
        }
    }
    if (open && prefs != null) {
        ModalBottomSheet(
            onDismissRequest = { open = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            CompanionOptions(prefs, controller::change) { open = false }
        }
    }
}

@Composable
internal fun CompanionOptions(
    prefs: CompanionPreferences,
    change: (CompanionPreferences) -> Unit,
    dismiss: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("AI Companion", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = dismiss) { Text("Done") }
        }
        Toggle("Enable AI Companion", prefs.enabled, "Saved on this device for your account.") { change(prefs.copy(enabled = it)) }
        if (prefs.enabled) {
            CompanionAvatar(prefs, Performance(preview = true), Modifier.size(136.dp).align(Alignment.CenterHorizontally))
            Choices("Animation style", CompanionStyle.entries, prefs.style) { change(prefs.copy(style = it)) }
            HorizontalDivider()
            Toggle("Show in new voice calls", prefs.auto, "You can also turn it on or off during a call.") { change(prefs.copy(auto = it)) }
            Column {
                Choices("Text chats", ChatCompanion.entries, prefs.text) { change(prefs.copy(text = it)) }
                Hint("Activity shows progress. Expressive also uses AI to react to new messages.")
            }
            Column {
                Choices("Background tasks", BackgroundCompanion.entries, prefs.background) { change(prefs.copy(background = it)) }
                Hint("Important shows approvals and results after you leave a chat. All includes work in progress.")
            }
            HorizontalDivider()
            Toggle("Personalize AI reactions", prefs.personalize, "Use available GAIA identity and memory context.") {
                change(prefs.copy(personalize = it))
            }
            Toggle("Always show a still image", prefs.still, "Skip animation and AI reaction requests.") { change(prefs.copy(still = it)) }
            Hint(
                "Live models and Expressive chats may use extra AI requests. " +
                    "Other calls use audio levels. Preview runs locally.",
            )
            TextButton(onClick = { change(CompanionPreferences()) }) { Text("Reset to defaults") }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Toggle(
    label: String,
    checked: Boolean,
    hint: String,
    update: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = update),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Hint(hint)
        }
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun <T : Enum<T>> Choices(
    label: String,
    options: List<T>,
    selected: T,
    update: (T) -> Unit,
) {
    Column {
        Text(label, style = MaterialTheme.typography.titleSmall)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, value ->
                SegmentedButton(
                    selected = value == selected,
                    onClick = { update(value) },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    icon = {},
                ) { Text(value.name, style = MaterialTheme.typography.labelMedium) }
            }
        }
    }
}
