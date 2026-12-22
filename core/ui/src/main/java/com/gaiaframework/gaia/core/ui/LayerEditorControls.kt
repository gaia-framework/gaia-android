package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material3.Button
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** Use Android's actual dynamic palette inside the offline artwork surface. */
internal fun ColorScheme.editorPalette(): JSONObject {
    val colors =
        mapOf(
            "page" to surface,
            "panel" to surfaceContainerLow,
            "field" to surface,
            "ink" to onSurface,
            "muted" to onSurfaceVariant,
            "line" to outline,
            "edge" to outlineVariant,
            "stage" to surfaceContainerHighest,
            "accent" to primary,
        )
    return JSONObject(colors.mapValues { "#" + Integer.toHexString(it.value.toArgb()).takeLast(6) })
}

@Composable
internal fun LayerToolbar(
    close: () -> Unit,
    showOriginal: () -> Unit,
    canUndo: Boolean,
    unsaved: Boolean,
    undo: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        GaiaIconButton(stringResource(R.string.layers_close), Icons.Outlined.Close, close)
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.layers_editor),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (unsaved) {
                Text(
                    stringResource(R.string.layers_unsaved),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        GaiaIconButton(stringResource(R.string.layers_original), Icons.Outlined.Compare, showOriginal)
        GaiaIconButton(stringResource(R.string.layers_undo), Icons.AutoMirrored.Outlined.Undo, undo, enabled = canUndo)
    }
}

@Composable
internal fun LayerFileActions(
    enabled: Boolean,
    feedback: Int?,
    exportPng: () -> Unit,
    exportSvg: () -> Unit,
    save: () -> Unit,
) {
    var export by remember { mutableStateOf(false) }
    HorizontalDivider()
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (feedback != null) {
            Text(
                stringResource(feedback),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = if (feedback == R.string.layers_save_failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
        Box {
            OutlinedButton(onClick = { export = true }, enabled = enabled) {
                Text(stringResource(R.string.layers_export))
                Icon(Icons.Outlined.ArrowDropDown, null)
            }
            DropdownMenu(expanded = export, onDismissRequest = { export = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.layers_png)) },
                    onClick = {
                        export = false
                        exportPng()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.layers_svg)) },
                    onClick = {
                        export = false
                        exportSvg()
                    },
                )
            }
        }
        Button(onClick = save, enabled = enabled) { Text(stringResource(R.string.layers_save)) }
    }
}
