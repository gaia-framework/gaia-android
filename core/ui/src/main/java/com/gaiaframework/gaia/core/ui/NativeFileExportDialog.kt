package com.gaiaframework.gaia.core.ui

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.model.MediaExport

/** A save chooses one document; Share retains the existing temporary FileProvider handoff. */
@Composable
fun NativeFileExportDialog(
    export: MediaExport?,
    owner: Long?,
    claimExport: (Long?) -> MediaExport?,
    isOwnerCurrent: (Long?) -> Boolean,
    onNotice: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestOwner by rememberUpdatedState(owner)
    val currentOwner by rememberUpdatedState(isOwnerCurrent)
    val notice by rememberUpdatedState(onNotice)
    val presentation =
        remember {
            NativeFileExportPresentation({ id -> latestOwner == id && currentOwner(id) }, { notice(it) })
        }
    DisposableEffect(owner) { onDispose { presentation.cancel() } }
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            presentation.documentResult(context, result.resultCode, result.data?.data, latestOwner, scope)
        }
    if (export != null && owner != null) {
        FileExportActions(export, { claimExport(owner) }, { claimed ->
            presentation.prepare(owner, claimed)
            runCatching { save.launch(createDocumentIntent(claimed.mimeType, claimed.fileName)) }
                .onFailure {
                    presentation.cancel()
                    notice("Could not open Save. Download the file again and retry.")
                }
        }, { claimed ->
            runCatching { context.startActivity(Intent.createChooser(shareFileIntent(claimed), "Share ${claimed.fileName}")) }
                .onFailure { notice("Could not open Share. Download the file again and retry.") }
        })
    }
    if (presentation.savingOwner != null && presentation.savingOwner == owner) {
        SavingFileNotice {
            presentation.cancel()
            notice("File save cancelled.")
        }
    }
}

@Composable
private fun FileExportActions(
    export: MediaExport,
    claim: () -> MediaExport?,
    save: (MediaExport) -> Unit,
    share: (MediaExport) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { claim() },
        title = { Text("File ready") },
        text = { Text("Save or share ${export.fileName}. This private copy expires after 10 minutes.") },
        confirmButton = { TextButton(onClick = { claim()?.let(save) }) { Text("Save") } },
        dismissButton = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { claim()?.let(share) }) { Text("Share") }
                TextButton(onClick = { claim() }) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun SavingFileNotice(cancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = cancel,
        title = { Text("Saving file…") },
        text = { Text("Writing the file to your selected destination.") },
        confirmButton = { TextButton(onClick = cancel) { Text("Cancel") } },
    )
}

internal fun createDocumentIntent(
    mimeType: String,
    fileName: String,
): Intent =
    Intent(Intent.ACTION_CREATE_DOCUMENT)
        .addCategory(Intent.CATEGORY_OPENABLE)
        .setType(mimeType)
        .putExtra(Intent.EXTRA_TITLE, fileName)

private fun shareFileIntent(export: MediaExport): Intent {
    val uri = Uri.parse(export.contentUri)
    return Intent(Intent.ACTION_SEND)
        .setType(export.mimeType)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply { clipData = ClipData.newRawUri(export.fileName, uri) }
}
