package com.gaiaframework.gaia.core.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.media.ExifInterface
import androidx.compose.ui.geometry.Size
import com.gaiaframework.gaia.core.model.MaskStroke
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

internal data class PaintSource(
    val preview: Bitmap,
    val width: Int,
    val height: Int,
)

internal fun decodePaintSource(
    bytes: ByteArray,
    pixelLimit: Int,
    requireStatic: Boolean = true,
): PaintSource {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    require(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outWidth.toLong() * bounds.outHeight <= pixelLimit)
    if (requireStatic && !isStaticPaintImage(bytes, bounds.outMimeType)) throw UnsupportedPaintImage()
    val orientation = orientation(bytes)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1280) sample *= 2
    val decoded = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }))
    val bitmap = orientedBitmap(decoded, orientation)
    return if (orientation in 5..8) {
        PaintSource(bitmap, bounds.outHeight, bounds.outWidth)
    } else {
        PaintSource(bitmap, bounds.outWidth, bounds.outHeight)
    }
}

internal fun drawMaskStroke(
    canvas: Canvas,
    stroke: MaskStroke,
    size: Size,
    color: Int,
    clear: Boolean = false,
) {
    val width = size.width
    val height = size.height
    val points = stroke.points
    if (points.isEmpty()) return
    val radius = stroke.radius * minOf(width, height)
    val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).also {
            it.color = color
            it.strokeWidth = 2 * radius
            it.strokeCap = Paint.Cap.ROUND
            it.strokeJoin = Paint.Join.ROUND
            if (clear) it.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
        }
    val first = points.first()
    if (points.size == 1) {
        canvas.drawCircle(first.x * width, first.y * height, radius, paint)
    } else {
        val path =
            Path().apply {
                moveTo(first.x * width, first.y * height)
                for (i in 1 until points.size) lineTo(points[i].x * width, points[i].y * height)
            }
        paint.style = Paint.Style.STROKE
        canvas.drawPath(path, paint)
    }
}

internal fun renderEditMask(
    width: Int,
    height: Int,
    strokes: List<MaskStroke>,
): ByteArray? {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    return try {
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        strokes.forEach { drawMaskStroke(canvas, it, Size(width.toFloat(), height.toFloat()), if (it.erase) Color.BLACK else Color.WHITE) }
        val row = IntArray(width)
        if ((0 until height).none { y ->
                bitmap.getPixels(row, 0, width, 0, y, width, 1)
                row.any { Color.red(it) > 0 }
            }
        ) {
            return null
        }
        ByteArrayOutputStream().use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            out.toByteArray()
        }
    } finally {
        bitmap.recycle()
    }
}

private fun orientationMatrix(orientation: Int) =
    Matrix().apply {
        when (orientation) {
            2 -> setScale(-1f, 1f)
            3 -> setRotate(180f)
            4 -> setScale(1f, -1f)
            5 -> {
                setRotate(90f)
                postScale(-1f, 1f)
            }
            6 -> setRotate(90f)
            7 -> {
                setRotate(-90f)
                postScale(-1f, 1f)
            }
            8 -> setRotate(-90f)
        }
    }

internal class UnsupportedPaintImage : IllegalArgumentException()

private fun orientation(bytes: ByteArray): Int =
    try {
        ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }

private fun orientedBitmap(
    decoded: Bitmap,
    orientation: Int,
): Bitmap {
    val matrix = orientationMatrix(orientation)
    val bitmap = if (matrix.isIdentity) decoded else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    if (bitmap !== decoded) decoded.recycle()
    return bitmap
}
