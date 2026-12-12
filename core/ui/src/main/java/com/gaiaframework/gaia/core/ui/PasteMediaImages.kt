package com.gaiaframework.gaia.core.ui

import android.content.ClipboardManager
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

@Composable
fun PasteMediaImages(
    enabled: Boolean,
    onImages: (List<String>) -> Unit,
) {
    val context = LocalContext.current
    var unavailable by remember { mutableStateOf(false) }
    TextButton(onClick = {
        val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
        val images =
            (0 until (clip?.itemCount ?: 0)).mapNotNull { index ->
                clip
                    ?.getItemAt(index)
                    ?.uri
                    ?.takeIf { it.scheme == "content" }
                    ?.toString()
            }
        unavailable = images.isEmpty()
        if (images.isNotEmpty()) onImages(images)
    }, enabled = enabled) { Text("Paste images") }
    if (unavailable) Text("Copy an image to paste it here.")
}
