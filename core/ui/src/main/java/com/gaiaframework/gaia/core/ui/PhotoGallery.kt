package com.gaiaframework.gaia.core.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.gaia.core.model.SavedImageReference
import kotlinx.coroutines.launch

@Composable
internal fun PhotoGallery(
    reference: SavedImageReference,
    initial: NativeImagePresentation,
    gallery: List<SavedImageReference>,
    close: () -> Unit,
) {
    val photos =
        remember(reference.mediaId) {
            gallery.takeIf { entries -> entries.any { it.mediaId == reference.mediaId } } ?: listOf(reference)
        }
    val pager = rememberPagerState(initialPage = photos.indexOfFirst { it.mediaId == reference.mediaId }) { photos.size }
    val repository = LocalImageMediaRepository.current
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(pager, modifier = Modifier.fillMaxSize(), key = { photos[it].mediaId }) { page ->
                val id = photos[page].mediaId
                val state = remember(id, repository) { if (id == reference.mediaId) initial else NativeImagePresentation(id, repository) }
                LaunchedEffect(state) { state.load() }
                val bitmap = state.bitmap
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (bitmap != null) {
                        ZoomablePhoto(bitmap, state.fileName)
                    } else if (state.error != null) {
                        Text(state.error.orEmpty(), color = Color.White)
                    } else {
                        CircularProgressIndicator()
                    }
                }
            }
            GaiaFilledIconButton(
                stringResource(R.string.gaia_ui_close_image),
                Icons.Outlined.Close,
                close,
                Modifier.align(Alignment.TopEnd).padding(16.dp),
            )
            if (photos.size > 1) {
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(16.dp).background(Color.Black),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GaiaFilledIconButton(
                        stringResource(R.string.photo_previous),
                        Icons.AutoMirrored.Outlined.ArrowBack,
                        { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                        enabled = pager.canScrollBackward,
                    )
                    Text(stringResource(R.string.photo_position, pager.currentPage + 1, photos.size), color = Color.White)
                    GaiaFilledIconButton(
                        stringResource(R.string.photo_next),
                        Icons.AutoMirrored.Outlined.ArrowForward,
                        { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                        enabled = pager.canScrollForward,
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomablePhoto(
    bitmap: Bitmap,
    name: String,
) {
    var zoom by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val gestures =
        rememberTransformableState { scale, pan, _ ->
            zoom = (zoom * scale).coerceIn(1f, 8f)
            offset = if (zoom == 1f) Offset.Zero else offset + pan
        }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Image(
            bitmap.asImageBitmap(),
            name,
            contentScale = ContentScale.Fit,
            modifier =
                Modifier
                    .fillMaxSize()
                    .graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = offset.x, translationY = offset.y)
                    .transformable(gestures, canPan = { zoom > 1f }),
        )
        GaiaFilledIconButton(
            stringResource(R.string.gaia_ui_fit_image),
            Icons.Outlined.FitScreen,
            {
                zoom = 1f
                offset = Offset.Zero
            },
            Modifier.align(Alignment.TopStart).padding(16.dp),
        )
    }
}
