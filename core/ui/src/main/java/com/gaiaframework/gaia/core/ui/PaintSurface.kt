package com.gaiaframework.gaia.core.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.toSize
import com.gaiaframework.gaia.core.model.BrushPoint
import com.gaiaframework.gaia.core.model.MaskStroke

private class PaintViewport {
    var zoom by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)

    fun bounds(
        view: Size,
        bitmap: Bitmap,
        scale: Float = zoom,
        translation: Offset = pan,
    ): RectF {
        val fit = minOf(view.width / bitmap.width, view.height / bitmap.height) * scale
        val halfW = bitmap.width * fit / 2
        val halfH = bitmap.height * fit / 2
        val maxX = maxOf(halfW - view.width / 2, 0f)
        val maxY = maxOf(halfH - view.height / 2, 0f)
        val cx = view.width / 2 + translation.x.coerceIn(-maxX, maxX)
        val cy = view.height / 2 + translation.y.coerceIn(-maxY, maxY)
        return RectF(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
    }

    fun move(
        view: Size,
        bitmap: Bitmap,
        centroid: Offset,
        delta: Offset,
        scale: Float,
    ) {
        val old = bounds(view, bitmap)
        val next = (zoom * scale).coerceIn(1f, 8f)
        val center = Offset(view.width / 2, view.height / 2)
        val target = centroid + (Offset(old.centerX(), old.centerY()) - centroid) * (next / zoom) + delta
        val bounded = bounds(view, bitmap, next, target - center)
        pan = Offset(bounded.centerX(), bounded.centerY()) - center
        zoom = next
    }
}

@Composable
internal fun PaintSurface(
    bitmap: Bitmap,
    state: PaintEditorState,
    modifier: Modifier,
) {
    val viewport = remember(bitmap) { PaintViewport() }
    var current by remember { mutableStateOf<MaskStroke?>(null) }
    val label = stringResource(R.string.paint_canvas)
    Canvas(
        modifier.clipToBounds().semantics { contentDescription = label }.pointerInput(bitmap, state.mode, state.radius, state.working) {
            if (!state.working) {
                if (state.mode == PaintMode.MOVE) {
                    detectTransformGestures { centroid, delta, scale, _ -> viewport.move(size.toSize(), bitmap, centroid, delta, scale) }
                } else {
                    try {
                        traceStroke(bitmap, viewport, state) { current = it }
                    } finally {
                        current = null
                    }
                }
            }
        },
    ) {
        drawIntoCanvas { target ->
            val canvas = target.nativeCanvas
            val bounds = viewport.bounds(size, bitmap)
            canvas.drawBitmap(bitmap, null, bounds, Paint(Paint.FILTER_BITMAP_FLAG))
            canvas.saveLayer(bounds, null)
            canvas.translate(bounds.left, bounds.top)
            canvas.clipRect(0f, 0f, bounds.width(), bounds.height())
            val frame = Size(bounds.width(), bounds.height())

            fun draw(stroke: MaskStroke) = drawMaskStroke(canvas, stroke, frame, 0xAA087DFF.toInt(), stroke.erase)
            state.strokes.forEach(::draw)
            current?.let(::draw)
            canvas.restore()
        }
    }
}

private fun RectF.normalized(pos: Offset) =
    BrushPoint(
        ((pos.x - left) / width()).coerceIn(0f, 1f),
        ((pos.y - top) / height()).coerceIn(0f, 1f),
    )

private fun MaskStroke.append(point: BrushPoint): MaskStroke =
    if (point != points.last() && points.size < 4096) copy(points = points + point) else this

private suspend fun PointerInputScope.traceStroke(
    bitmap: Bitmap,
    viewport: PaintViewport,
    state: PaintEditorState,
    preview: (MaskStroke?) -> Unit,
) {
    awaitEachGesture {
        val down = awaitFirstDown()
        val view = size.toSize()
        val bounds = viewport.bounds(view, bitmap)
        var line =
            if (bounds.contains(down.position.x, down.position.y)) {
                MaskStroke(listOf(bounds.normalized(down.position)), state.radius, state.mode == PaintMode.ERASE)
            } else {
                null
            }
        preview(line)
        down.consume()
        do {
            val event = awaitPointerEvent()
            if (event.changes.size > 1) {
                // A two-finger gesture owns this entire contact sequence, including its final single-finger lift.
                line = null
                val center = event.calculateCentroid(useCurrent = false)
                if (center != Offset.Unspecified) viewport.move(view, bitmap, center, event.calculatePan(), event.calculateZoom())
            } else {
                event.changes.firstOrNull()?.let { line = line?.append(bounds.normalized(it.position)) }
            }
            preview(line)
            event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
        line?.let(state::finish)
        preview(null)
    }
}
