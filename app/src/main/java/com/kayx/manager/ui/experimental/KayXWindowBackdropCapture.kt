package com.kayx.manager.ui.experimental

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.annotation.RequiresApi

/**
 * Captures a real Window region for the AGSL glass renderer without feeding the
 * icon's own pixels back into its refraction texture.
 *
 * [sourceRectOnWindow] includes a small margin around the icon. The icon bounds
 * inside that capture are replaced with a smooth interpolation of the actual
 * surrounding edge pixels, then only that sanitized icon-sized crop is returned.
 *
 * Callers must throttle captures (normally one snapshot after layout/content
 * settles), recycle returned bitmaps when replaced, and avoid capturing while
 * the window is not visible. This class deliberately does not schedule frames.
 */
@RequiresApi(Build.VERSION_CODES.O)
internal object KayXWindowBackdropCapture {

    fun captureExcluding(
        window: Window,
        sourceRectOnWindow: Rect,
        excludedRectInCapture: Rect,
        onResult: (Bitmap?) -> Unit
    ) {
        require(!sourceRectOnWindow.isEmpty) { "Source rectangle must not be empty" }
        require(!excludedRectInCapture.isEmpty) { "Excluded rectangle must not be empty" }

        val width = sourceRectOnWindow.width()
        val height = sourceRectOnWindow.height()
        require(
            excludedRectInCapture.left >= 0 &&
                excludedRectInCapture.top >= 0 &&
                excludedRectInCapture.right <= width &&
                excludedRectInCapture.bottom <= height
        ) { "Excluded rectangle must be inside the captured region" }
        require(
            excludedRectInCapture.left > 0 &&
                excludedRectInCapture.top > 0 &&
                excludedRectInCapture.right < width &&
                excludedRectInCapture.bottom < height
        ) { "Capture must include at least a one-pixel margin around the excluded icon" }

        val capture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val handler = Handler(Looper.getMainLooper())

        try {
            PixelCopy.request(window, Rect(sourceRectOnWindow), capture, { result ->
                if (result != PixelCopy.SUCCESS) {
                    capture.recycle()
                    onResult(null)
                    return@request
                }

                val safeCrop = runCatching {
                    interpolateExcludedRegion(capture, excludedRectInCapture)
                    Bitmap.createBitmap(
                        capture,
                        excludedRectInCapture.left,
                        excludedRectInCapture.top,
                        excludedRectInCapture.width(),
                        excludedRectInCapture.height()
                    )
                }.getOrNull()
                capture.recycle()
                onResult(safeCrop)
            }, handler)
        } catch (_: RuntimeException) {
            if (!capture.isRecycled) capture.recycle()
            onResult(null)
        }
    }

    /**
     * Reconstructs the excluded area from the four real corner samples outside
     * it. This removes the target icon's glyph/glass pixels from the source while
     * preserving a locally plausible backdrop for a small refraction offset.
     */
    private fun interpolateExcludedRegion(bitmap: Bitmap, excluded: Rect) {
        val left = (excluded.left - 1).coerceAtLeast(0)
        val top = (excluded.top - 1).coerceAtLeast(0)
        val right = excluded.right.coerceAtMost(bitmap.width - 1)
        val bottom = excluded.bottom.coerceAtMost(bitmap.height - 1)

        val c00 = bitmap.getPixel(left, top)
        val c10 = bitmap.getPixel(right, top)
        val c01 = bitmap.getPixel(left, bottom)
        val c11 = bitmap.getPixel(right, bottom)

        val innerWidth = excluded.width().coerceAtLeast(1)
        val innerHeight = excluded.height().coerceAtLeast(1)
        for (y in excluded.top until excluded.bottom) {
            val fy = ((y - excluded.top).toFloat() / innerHeight).coerceIn(0f, 1f)
            for (x in excluded.left until excluded.right) {
                val fx = ((x - excluded.left).toFloat() / innerWidth).coerceIn(0f, 1f)
                val topColor = mix(c00, c10, fx)
                val bottomColor = mix(c01, c11, fx)
                bitmap.setPixel(x, y, mix(topColor, bottomColor, fy))
            }
        }
    }

    private fun mix(start: Int, end: Int, fraction: Float): Int {
        val inverse = 1f - fraction
        return Color.argb(
            (Color.alpha(start) * inverse + Color.alpha(end) * fraction).toInt(),
            (Color.red(start) * inverse + Color.red(end) * fraction).toInt(),
            (Color.green(start) * inverse + Color.green(end) * fraction).toInt(),
            (Color.blue(start) * inverse + Color.blue(end) * fraction).toInt()
        )
    }
}
