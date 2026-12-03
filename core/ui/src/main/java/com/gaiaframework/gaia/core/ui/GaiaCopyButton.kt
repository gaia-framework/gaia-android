package com.gaiaframework.gaia.core.ui

import android.content.ClipData
import android.os.Build
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch

/** Copies the complete supplied text, preserving Markdown and line breaks. */
@Composable
fun GaiaCopyButton(
    text: String,
    label: String = stringResource(R.string.gaia_ui_copy_message),
) {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboardLabel = stringResource(R.string.gaia_ui_message)
    GaiaIconButton(label, Icons.Outlined.ContentCopy, {
        scope.launch {
            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(clipboardLabel, text)))
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                Toast.makeText(context, R.string.gaia_ui_message_copied, Toast.LENGTH_SHORT).show()
            }
        }
    })
}
