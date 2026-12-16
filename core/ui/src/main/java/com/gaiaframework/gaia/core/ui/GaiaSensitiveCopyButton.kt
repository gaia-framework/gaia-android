package com.gaiaframework.gaia.core.ui

import android.content.ClipData
import android.os.PersistableBundle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch

/** Explicit copy only; suppress system clipboard previews for credentials. */
@Composable
fun GaiaSensitiveCopyButton(
    value: String,
    copyLabel: String = stringResource(R.string.gaia_ui_copy_secret),
    contentLabel: String = stringResource(R.string.gaia_ui_secret),
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember(value) { mutableStateOf(false) }
    TextButton(onClick = {
        scope.launch {
            val clip = ClipData.newPlainText(contentLabel, value)
            clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            clipboard.setClipEntry(ClipEntry(clip))
            copied = true
        }
    }) { Text(if (copied) stringResource(R.string.gaia_ui_secret_copied) else copyLabel) }
}
