package com.gaiaframework.gaia.core.ui.voice

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.ui.R

/** Launch only a file explicitly requested through the task's authenticated media-ID action. */
@Composable
internal fun VoiceTaskArtifact(
    review: VoiceReviewState,
    onReview: (VoiceReviewAction) -> Unit,
) {
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(review.artifact) {
        val artifact = review.artifact ?: return@LaunchedEffect
        onReview(VoiceReviewAction.ArtifactOpened)
        error = null

        try {
            val uri = Uri.parse(artifact.contentUri)

            if (uri.scheme != "content") {
                error = "The task file is unavailable. Try opening it again."
                return@LaunchedEffect
            }
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, artifact.mimeType)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .apply { clipData = ClipData.newRawUri(artifact.fileName, uri) },
            )
        } catch (_: android.content.ActivityNotFoundException) {
            error = "No application is available to open this file."
        } catch (_: SecurityException) {
            error = "Access to the task file expired. Try opening it again."
        }
    }

    if (review.openingArtifact) Text(stringResource(R.string.gaia_ui_preparing_task_file))
    error?.let { Text(it) }
}
