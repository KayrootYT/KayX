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
 * Captures one shared Window snapshot and derives sanitized icon-sized crops.
 *
 * Each excluded rectangle is expressed relative to [sourceRectOnWindow]. The
 * source rectangle must include at least a one-pixel margin around every icon.
 * The returned map owns its bitmaps; callers must recycle them when replaced.
 *
 * This is intentionally one-shot. The caller owns batching/throttling and should
 * capture only after layout/content settles, never once per animation frame.
 */
@RequiresApi(Build.VERSION_CODES.O)
internal object KayXWindowBackdropCapture {

    fun captureBatchExcluding(
        window: Window,
        sourceRectOnWindow: Rect,
        excludedRectsInCapture: Map<String, Rect>,
        onResult: (Map<String, Bitmap>) -> Unit
    ) {
        require(!sourceRectOnWindow.isEmpty) { "Source rectangle must not be empty" }
        require(excludedRectsInCapture.isNotEmpty()) { "At least one icon rectangle is required" }

        val width = sourceRectOnWindow.width()
        val height = sourceRectOnWindow.height()
        excludedRectsInCapture.forEach { (key, rect) ->
            require(key.isNotBlank()) { "Icon keys must not be blank" }
            require(!rect.isEmpty) { "Icon rectangle for $key must not be empty" }
            require(rect.left > 0 && rect.top > 0 && rect.right < width && rect.bottom < height) {
                "Capture must include a one-pixel margin around icon $key"
            }
        }

        val capture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val handler = Handler(Looper.getMainLooper())
        try {
            PixelCopy.request(window, Rect(sourceRectOnWindow), capture, { result ->
                if (result != PixelCopy.SUCCESS) {
                    capture.recycle()
                    onResult(emptyMap())
                    return@request
                }

                val crops = LinkedHashMap<String, Bitmap>()
                excludedRectsInCapture.forEach { (key, iconRect) ->
                    runCatching {
                        // Each icon is processed from the untouched shared image.
                        val patch = Bitmap.createBitmap(
                            capture,
                            iconRect.left - 1,
                            iconRect.top - 1,
                            iconRect.width() + 2,
                            iconRect.height() + 2
                        )
                        val localIcon = Rect(1, 1, patch.width - 1, patch.height - 1)
                        interpolateExcludedRegion(patch, localIcon)
                        val crop = Bitmap.createBitmap(
                            patch,
                            localIcon.left,
                            localIcon.top,
                            localIcon.width(),
                            localIcon.height()
                        )
                        patch.recycle()
                        crops[key] = crop
                    }
                }
                capture.recycle()
                onResult(crops)
            }, handler)
        } catch (_: RuntimeException) {
            if (!capture.isRecycled) capture.recycle()
            onResult(emptyMap())
        }
    }

    /** Single-icon compatibility entry point; also uses the shared batch path. */
    fun captureExcluding(
        window: Window,
        sourceRectOnWindow: Rect,
        excludedRectInCapture: Rect,
        onResult: (Bitmap?) -> Unit
    ) {
        captureBatchExcluding(
            window,
            sourceRectOnWindow,
            mapOf("icon" to excludedRectInCapture)
        ) { result -> onResult(result["icon"]) }
    }

    /** Reconstructs the excluded area from the four real corner samples outside it. */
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
