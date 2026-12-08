package com.kayx.manager.feature.home

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Removes only a detached white rectangular pedestal/backplate from legacy artwork.
 * The foreground icon and its white glyph/highlights are preserved because the
 * detector removes qualifying connected components in the lower artwork region only.
 */
@Composable
internal fun ArtworkImageWithoutWhiteChip(
    resourceId: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit
) {
    val context = LocalContext.current
    val cleaned = produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, resourceId) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val source = BitmapFactory.decodeResource(context.resources, resourceId)
                    ?: return@runCatching null
                removeWhitePedestal(source).asImageBitmap()
            }.getOrNull()
        }
    }.value

    if (cleaned != null) {
        Image(
            bitmap = cleaned,
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale
        )
    } else {
        // Keep the icon visible while the one-time background cleanup is running.
        Image(
            painter = painterResource(resourceId),
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = contentScale
        )
    }
}

private fun removeWhitePedestal(source: Bitmap): Bitmap {
    val width = source.width
    val height = source.height
    if (width < 8 || height < 8) return source

    val pixels = IntArray(width * height)
    source.getPixels(pixels, 0, width, 0, 0, width, height)
    val visited = BooleanArray(pixels.size)
    val queue = IntArray(pixels.size)
    val minBottom = (height * .56f).toInt()
    val minArea = (pixels.size * .0018f).toInt().coerceAtLeast(12)
    var changed = false

    fun nearWhite(pixel: Int): Boolean {
        val alpha = pixel ushr 24
        if (alpha < 180) return false
        val red = pixel shr 16 and 0xff
        val green = pixel shr 8 and 0xff
        val blue = pixel and 0xff
        val low = minOf(red, green, blue)
        val high = maxOf(red, green, blue)
        return low >= 208 && high - low <= 34
    }

    for (start in pixels.indices) {
        if (visited[start] || !nearWhite(pixels[start])) continue
        var head = 0
        var tail = 0
        queue[tail++] = start
        visited[start] = true
        var minX = width
        var maxX = 0
        var minY = height
        var maxY = 0

        while (head < tail) {
            val index = queue[head++]
            val x = index % width
            val y = index / width
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y

            val left = if (x > 0) index - 1 else -1
            val right = if (x + 1 < width) index + 1 else -1
            val up = if (y > 0) index - width else -1
            val down = if (y + 1 < height) index + width else -1
            if (left >= 0 && !visited[left] && nearWhite(pixels[left])) {
                visited[left] = true
                queue[tail++] = left
            }
            if (right >= 0 && !visited[right] && nearWhite(pixels[right])) {
                visited[right] = true
                queue[tail++] = right
            }
            if (up >= 0 && !visited[up] && nearWhite(pixels[up])) {
                visited[up] = true
                queue[tail++] = up
            }
            if (down >= 0 && !visited[down] && nearWhite(pixels[down])) {
                visited[down] = true
                queue[tail++] = down
            }
        }

        val componentWidth = maxX - minX + 1
        val componentHeight = maxY - minY + 1
        val lowerCentered = minY >= minBottom &&
            (minX + maxX) / 2 in (width * .22f).toInt()..(width * .78f).toInt()
        val plateShape = componentWidth >= width * .16f &&
            componentHeight <= height * .32f &&
            componentWidth.toFloat() / componentHeight.coerceAtLeast(1) >= 1.25f

        if (tail >= minArea && lowerCentered && plateShape) {
            for (i in 0 until tail) {
                pixels[queue[i]] = pixels[queue[i]] and 0x00ffffff
            }
            changed = true
        }
    }

    if (!changed) return source
    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
        it.setPixels(pixels, 0, width, 0, 0, width, height)
    }
}
