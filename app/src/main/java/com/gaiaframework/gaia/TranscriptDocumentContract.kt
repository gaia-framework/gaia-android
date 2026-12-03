package com.gaiaframework.gaia

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.gaiaframework.gaia.feature.transcription.TranscriptionAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class TranscriptDocumentContract : ActivityResultContract<TranscriptExport, Uri?>() {
    override fun createIntent(
        context: Context,
        input: TranscriptExport,
    ): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(input.mimeType)
            .putExtra(Intent.EXTRA_TITLE, input.fileName)

    override fun parseResult(
        resultCode: Int,
        intent: Intent?,
    ): Uri? = intent?.data?.takeIf { resultCode == android.app.Activity.RESULT_OK }
}

@Composable
internal fun rememberTranscriptExporter(onAction: (TranscriptionAction) -> Unit): (TranscriptExport) -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<TranscriptExport?>(null) }
    val launcher =
        rememberLauncherForActivityResult(TranscriptDocumentContract()) { uri ->
            val export = pending
            pending = null
            if (uri != null && export != null) {
                scope.launch {
                    val saved =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                checkNotNull(
                                    context.contentResolver.openOutputStream(uri, "wt"),
                                ).use { it.write(export.content.toByteArray(Charsets.UTF_8)) }
                            }.isSuccess
                        }
                    if (!saved) {
                        onAction(
                            TranscriptionAction.PlatformError(
                                "The transcript could not be exported. Choose another destination and try again.",
                            ),
                        )
                    }
                }
            }
        }
    return {
        pending = it
        launcher.launch(it)
    }
}
