package com.gaiaframework.gaia.core.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gaiaframework.gaia.core.domain.features.ImageMediaRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Owned by remember(mediaId), not rememberSaveable: no private image state survives process death.
internal class NativeImagePresentation(
    private val id: String,
    private val repository: ImageMediaRepository?,
) {
    var bitmap by mutableStateOf<Bitmap?>(null)
        private set
    var mime by mutableStateOf("image/png")
        private set
    var fileName by mutableStateOf("gaia-image.png")
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var exporting by mutableStateOf(false)
        private set
    val canExport get() = bitmap != null && !exporting

    suspend fun load() {
        if (bitmap != null) return
        guarded("Image unavailable. It may have been removed or access may have changed.") {
            val original = checkNotNull(repository).original(id)
            val decoded = withContext(Dispatchers.Default) { downsample(original.bytes) }
            mime = original.mimeType
            fileName = original.fileName
            bitmap = decoded
        }
    }

    suspend fun save(
        context: Context,
        uri: Uri,
    ) = exportAction("The original image could not be saved.") {
        val original = checkNotNull(repository).original(id)
        withContext(Dispatchers.IO) { checkNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(original.bytes) } }
    }

    suspend fun share(context: Context) =
        exportAction("The original image could not be shared.") {
            val export = checkNotNull(repository).export(id)
            val uri = Uri.parse(export.contentUri)
            val intent =
                Intent(Intent.ACTION_SEND)
                    .setType(export.mimeType)
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    .apply { clipData = ClipData.newRawUri(export.fileName, uri) }
            context.startActivity(Intent.createChooser(intent, "Share image"))
        }

    private suspend fun exportAction(
        message: String,
        action: suspend () -> Unit,
    ) {
        if (exporting) return
        exporting = true
        try {
            guarded(message, action)
        } finally {
            exporting = false
        }
    }

    // Decoders, document providers and remote adapters throw different runtime exceptions.
    // Sanitize them at this UI boundary; structured cancellation always escapes.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun guarded(
        message: String,
        action: suspend () -> Unit,
    ) {
        try {
            action()
            error = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = message
        }
    }

    private fun downsample(bytes: ByteArray): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1120) sample *= 2
        return checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }))
    }
}
