package com.gaiaframework.gaia.core.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.model.SavedImageReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun SelectionOverlay(
    reference: SavedImageReference,
    modifier: Modifier,
) {
    val id = reference.editMaskMediaId
    val draft = reference.paintedDraft
    if (draft == null && id == null) return
    val repository = LocalImageMediaRepository.current
    var mask by remember(id, draft, repository) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(id, draft, repository) {
        try {
            val bytes = if (draft != null) draft.png else repository?.original(requireNotNull(id))?.bytes ?: return@LaunchedEffect
            mask =
                withContext(Dispatchers.Default) {
                    decodeSelectionPreview(bytes)
                }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // An expired or removed selection must not hide the underlying conversation image.
        }
    }
    mask?.let {
        val tint =
            remember {
                ColorFilter.colorMatrix(
                    ColorMatrix(
                        floatArrayOf(
                            0f,
                            0f,
                            0f,
                            0f,
                            8f,
                            0f,
                            0f,
                            0f,
                            0f,
                            125f,
                            0f,
                            0f,
                            0f,
                            0f,
                            255f,
                            0.67f,
                            0f,
                            0f,
                            0f,
                            0f,
                        ),
                    ),
                )
            }
        Image(it.asImageBitmap(), stringResource(R.string.paint_overlay), modifier, contentScale = ContentScale.Fit, colorFilter = tint)
    }
}

private fun decodeSelectionPreview(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1280) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
}
