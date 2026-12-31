package com.gaiaframework.code

import kotlin.math.sqrt

/** Browser dimensions are CSS pixels. The legacy guest has a fixed desktop viewport. */
data class BrowserViewport(
    val width: Int,
    val height: Int,
) {
    init {
        require(valid(width, height))
    }

    fun contains(
        x: Int,
        y: Int,
    ) = x in 0 until width && y in 0 until height

    companion object {
        const val MIN_DIMENSION = 160
        const val MAX_DIMENSION = 4096
        const val MAX_AREA = 8_388_608
        val legacy = BrowserViewport(1280, 720)

        internal fun valid(
            width: Int,
            height: Int,
        ) = width in MIN_DIMENSION..MAX_DIMENSION &&
            height in MIN_DIMENSION..MAX_DIMENSION &&
            width * height <= MAX_AREA

        fun fit(
            width: Int,
            height: Int,
        ): BrowserViewport {
            val w = width.coerceIn(MIN_DIMENSION, MAX_DIMENSION)
            val h = height.coerceIn(MIN_DIMENSION, MAX_DIMENSION)
            if (w * h <= MAX_AREA) return BrowserViewport(w, h)
            val scale = sqrt(MAX_AREA.toDouble() / (w * h))
            return BrowserViewport((w * scale).toInt(), (h * scale).toInt())
        }
    }
}
