package com.gaiaframework.gaia.feature.integrations.desk

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.provider.ContactsContract
import android.util.Patterns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.model.desk.DeskItem
import com.gaiaframework.gaia.core.model.desk.downloadable
import com.gaiaframework.gaia.feature.integrations.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Uri.isSelectedEmail(): Boolean {
    val id = lastPathSegment?.toLongOrNull()?.takeIf { it > 0 } ?: return false
    return this == ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, id) ||
        this == ContentUris.withAppendedId(ContactsContract.CommonDataKinds.Email.CONTENT_URI, id)
}

private fun Cursor.singleEmail(): String? {
    if (count != 1 || !moveToFirst()) return null
    if (getString(1) != ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE) return null
    val address = getString(0) ?: return null
    val pattern = Patterns.EMAIL_ADDRESS
    return address.takeIf { pattern.matcher(it).matches() }
}

internal fun selectedDeviceEmail(
    uri: Uri?,
    query: (Uri, Array<String>) -> Cursor?,
): String? {
    if (uri == null || !uri.isSelectedEmail()) return null
    val columns = arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS, ContactsContract.Data.MIMETYPE)
    return runCatching { query(uri, columns)?.use { it.singleEmail() } }.getOrElse {
        if (it is CancellationException || it is Error) throw it
        null
    }
}

@Composable
internal fun DeviceEmailPicker(add: (String) -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { response ->
            if (response.resultCode != android.app.Activity.RESULT_OK) return@rememberLauncherForActivityResult
            val uri = response.data?.data
            scope.launch {
                val address =
                    withContext(Dispatchers.IO) {
                        selectedDeviceEmail(uri) { selected, columns -> resolver.query(selected, columns, null, null, null) }
                    }
                failed = address == null
                address?.let(add)
            }
        }
    OutlinedButton({
        failed = false
        val intent = Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Email.CONTENT_URI)
        runCatching { picker.launch(intent) }.onFailure { failed = true }
    }) { Text(stringResource(R.string.desk_device)) }
    if (failed) Text(stringResource(R.string.desk_device_failed), color = MaterialTheme.colorScheme.error)
}

@Composable
internal fun DeskAttachments(
    items: List<DeskItem>,
    selected: String?,
    choose: (String?) -> Unit,
) {
    val available = items.filter { it.downloadable }
    if (available.isEmpty() && selected == null) return
    var expanded by remember { mutableStateOf(false) }
    if (selected != null) {
        val document = available.singleOrNull { it.id == selected }
        if (document == null) {
            Text(stringResource(R.string.desk_missing_attachment), color = MaterialTheme.colorScheme.error)
        } else {
            Text(document.input.title + " · " + deskTime(document.createdAt))
        }
        TextButton({ choose(null) }) { Text(stringResource(R.string.desk_remove)) }
    } else {
        TextButton({ expanded = !expanded }) { Text(stringResource(R.string.desk_private_files)) }
        if (expanded) {
            available.forEach { item ->
                TextButton({ choose(item.id) }) {
                    Text(item.input.title + " · " + deskTime(item.createdAt))
                }
            }
        }
    }
}

private suspend fun ContentResolver.writeExport(
    uri: Uri,
    bytes: ByteArray,
) {
    try {
        withContext(Dispatchers.IO) {
            requireNotNull(openOutputStream(uri, "wt")).use { it.write(bytes) }
        }
    } finally {
        bytes.fill(0)
    }
}

@Composable
internal fun DeskExport(
    item: DeskItem,
    model: DeskViewModel,
    enabled: Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    val (type, extension) =
        when (item.input.format) {
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to ".docx"
            "markdown" -> "text/markdown" to ".md"
            else -> "text/plain" to ".txt"
        }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(type)) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            scope.launch {
                saving = true
                val result =
                    runCatching {
                        require(uri.scheme == ContentResolver.SCHEME_CONTENT && uri.authority != context.packageName + ".files")
                        context.contentResolver.writeExport(uri, model.download(item))
                    }
                saving = false
                result.onSuccess { saved = true }.onFailure {
                    if (it is CancellationException) throw it
                    model.exportFailed()
                }
            }
        }
    Button(onClick = {
        saved = false
        val safeName =
            item.input.title
                .replace(Regex("[^\\p{L}\\p{N} _-]"), "_")
                .take(100) + extension
        runCatching { picker.launch(safeName) }.onFailure { model.exportFailed() }
    }, enabled = enabled && !saving) { Text(stringResource(R.string.desk_downloads)) }
    if (saved) Text(stringResource(R.string.desk_export))
}
