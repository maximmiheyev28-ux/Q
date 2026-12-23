package com.maxai.assistant

import android.graphics.Bitmap
import kotlin.math.abs

/**
 * Tiny sampled-frame comparator. It reads only a 24x48 thumbnail and never
 * stores screenshots; this keeps change detection cheap enough for live mode.
 */
internal class ScreenChangeDetector {
    private var baselineLuma: IntArray? = null

    data class Result(
        val averageDifference: Float,
        val changedFraction: Float
    ) {
        val isSignificant: Boolean
            get() = averageDifference >= 11f && changedFraction >= 0.075f
    }

    fun observe(frame: Bitmap): Result? {
        val sampleWidth = 24
        val sampleHeight = 48
        val thumbnail = Bitmap.createScaledBitmap(frame, sampleWidth, sampleHeight, true)
        val pixels = IntArray(sampleWidth * sampleHeight)
        try {
            thumbnail.getPixels(pixels, 0, sampleWidth, 0, 0, sampleWidth, sampleHeight)
        } finally {
            if (thumbnail !== frame && !thumbnail.isRecycled) thumbnail.recycle()
        }

        val luma = IntArray(pixels.size) { index ->
            val color = pixels[index]
            val red = (color shr 16) and 0xFF
            val green = (color shr 8) and 0xFF
            val blue = color and 0xFF
            (red * 3 + green * 6 + blue) / 10
        }

        val baseline = baselineLuma
        if (baseline == null || baseline.size != luma.size) {
            baselineLuma = luma
            return null
        }

        var differenceTotal = 0L
        var changedPixels = 0
        for (index in luma.indices) {
            val difference = abs(luma[index] - baseline[index])
            differenceTotal += difference
            if (difference >= 20) changedPixels++
        }

        val result = Result(
            averageDifference = differenceTotal.toFloat() / luma.size,
            changedFraction = changedPixels.toFloat() / luma.size
        )
        // Keep the last meaningful scene as the baseline, so gradual changes accumulate.
        if (result.isSignificant) baselineLuma = luma
        return result
    }

    fun reset() {
        baselineLuma = null
    }
}
