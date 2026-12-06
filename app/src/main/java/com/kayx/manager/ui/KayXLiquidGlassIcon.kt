package com.kayx.manager.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.kayx.manager.ui.experimental.KayXGlassShaderPrototype
import kotlin.math.roundToInt
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Clear, code-drawn glass icon. The substrate stays transparent: category
 * colour belongs to the raised pictogram and its local reflected light only.
 */
@Composable
fun KayXLiquidGlassIcon(
    kind: String,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
    dark: Boolean = false,
    amoled: Boolean = false,
    /** Optional cropped snapshot of the content directly behind this icon. */
    backdrop: Bitmap? = null
) {
    val density = LocalDensity.current
    val sizePx = with(density) { size.toPx() }
    val runtimeShader = remember(backdrop, sizePx, tint) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            backdrop != null && !backdrop.isRecycled
        ) {
            runCatching {
                KayXGlassShaderPrototype.create(
                    backdrop = backdrop,
                    widthPx = sizePx,
                    heightPx = sizePx,
                    radiusPx = sizePx * .25f,
                    symbolColor = tint,
                    refractionPx = 3.2f
                )
            }.getOrNull()
        } else null
    }
    val shaderPaint = remember(runtimeShader) {
        runtimeShader?.let { shader ->
            Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
        }
    }

    Canvas(modifier = modifier.size(size)) {
        // AGSL is drawn only on a hardware-accelerated Android Canvas. Software
        // previews and API 26–32 keep the established Compose renderer below.
        if (shaderPaint != null) {
            drawIntoCanvas { canvas ->
                if (canvas.nativeCanvas.isHardwareAccelerated) {
                    canvas.nativeCanvas.drawRect(
                        0f, 0f, this.size.width, this.size.height, shaderPaint
                    )
                }
            }
        }
        val sx = this.size.width / 100f
        val sy = this.size.height / 100f
        withTransform({ scale(sx, sy, pivot = Offset.Zero) }) {
            val white = Color.White
            val edge = if (dark) Color(0xFFEAF5FF) else Color(0xFF64758B)
            val edgeAlpha = if (dark) .62f else .38f
            val symbolBlue = Color(0xFF2589F5)
            val symbolCyan = Color(0xFF69D6FF)
            val symbolDeep = Color(0xFF1556C0)

            // Ambient contact shadow: neutral and very restrained.
            drawRoundRect(
                Brush.verticalGradient(listOf(Color.Black.copy(alpha = if (dark) .24f else .09f), Color.Transparent)),
                Offset(9f, 11f), Size(82f, 82f), CornerRadius(25f)
            )

            // Clear glass substrate: no opaque or saturated tile fill.
            drawRoundRect(
                Brush.verticalGradient(
                    listOf(
                        white.copy(alpha = if (dark) .075f else .12f),
                        white.copy(alpha = if (amoled) .018f else .035f),
                        white.copy(alpha = if (dark) .045f else .065f)
                    )
                ),
                Offset(8f, 6f), Size(84f, 84f), CornerRadius(25f)
            )
            // Inner optical face and subtle lower thickness.
            drawRoundRect(
                white.copy(alpha = if (dark) .035f else .055f),
                Offset(12f, 10f), Size(76f, 75f), CornerRadius(21f)
            )
            drawRoundRect(
                edge.copy(alpha = edgeAlpha),
                Offset(8.8f, 6.8f), Size(82.4f, 82.4f), CornerRadius(24.5f),
                style = Stroke(1.25f)
            )
            drawRoundRect(
                white.copy(alpha = if (dark) .23f else .32f),
                Offset(11.5f, 9.5f), Size(77f, 76f), CornerRadius(21.5f),
                style = Stroke(.65f)
            )
            // Fresnel-like edge glints and broad top reflection.
            drawLine(white.copy(alpha = .82f), Offset(21f, 17f), Offset(29f, 11f), 1.25f)
            drawLine(white.copy(alpha = .55f), Offset(29f, 11f), Offset(43f, 8.8f), .8f)
            drawLine(white.copy(alpha = .28f), Offset(18f, 31f), Offset(16f, 54f), .75f)
            drawLine(white.copy(alpha = .24f), Offset(82f, 47f), Offset(80f, 69f), .75f)
            val sheen = Path().apply {
                moveTo(25f, 9f); cubicTo(40f, 5f, 66f, 6f, 79f, 15f)
                cubicTo(65f, 20f, 42f, 20f, 21f, 16f); close()
            }
            drawPath(sheen, Brush.verticalGradient(listOf(white.copy(alpha = .25f), white.copy(alpha = .025f), Color.Transparent)))

            // Colour bounce is local to the raised object, never a coloured tile.
            drawCircle(tint.copy(alpha = if (dark) .12f else .10f), 19f, Offset(51f, 53f))
            drawCircle(tint.copy(alpha = .07f), 12f, Offset(51f, 53f))

            when (kind.lowercase()) {
                "images", "gallery" -> {
                    // Rear glass/photo plate, slightly offset to reveal depth.
                    val rear = Path().apply {
                        moveTo(28f, 28f); quadraticTo(28f, 24f, 33f, 24f)
                        lineTo(69f, 24f); quadraticTo(74f, 24f, 74f, 29f)
                        lineTo(74f, 61f); quadraticTo(74f, 65f, 69f, 65f)
                        lineTo(33f, 65f); quadraticTo(28f, 65f, 28f, 60f); close()
                    }
                    drawPath(rear, symbolDeep.copy(alpha = .24f))
                    drawPath(rear, Brush.linearGradient(listOf(Color(0xFFBCEBFF), Color(0xFF438FEA), Color(0xFF2465CB)), Offset(26f, 22f), Offset(74f, 68f)))
                    drawPath(rear, white.copy(alpha = .64f), style = Stroke(1f))
                    // Front raised photo pane.
                    val front = Path().apply {
                        moveTo(23f, 33f); quadraticTo(23f, 29f, 28f, 29f)
                        lineTo(65f, 29f); quadraticTo(70f, 29f, 70f, 34f)
                        lineTo(70f, 67f); quadraticTo(70f, 71f, 65f, 71f)
                        lineTo(28f, 71f); quadraticTo(23f, 71f, 23f, 66f); close()
                    }
                    drawPath(front, symbolDeep.copy(alpha = .42f))
                    drawPath(front, Brush.linearGradient(listOf(Color(0xFF83DFFF), Color(0xFF2685E9), Color(0xFF175BC4)), Offset(25f, 30f), Offset(67f, 72f)))
                    drawPath(front, Color(0xFFDAF7FF).copy(alpha = .92f), style = Stroke(1.15f))
                    // Sun disc with warm, natural colour.
                    drawCircle(Color(0xFFFFD66E), 6.1f, Offset(57f, 42f))
                    drawCircle(Color(0xFFFFF0B5), 3.4f, Offset(55.5f, 40.5f))
                    // Symmetrical mountain silhouette, carefully centred.
                    val mountainShadow = Path().apply {
                        moveTo(27f, 65f); lineTo(40f, 49f); lineTo(48f, 57f)
                        lineTo(56f, 48f); lineTo(67f, 65f); close()
                    }
                    drawPath(mountainShadow, symbolDeep.copy(alpha = .55f))
                    val mountain = Path().apply {
                        moveTo(27f, 63f); lineTo(40f, 47f); lineTo(48f, 55f)
                        lineTo(56f, 46f); lineTo(67f, 63f); close()
                    }
                    drawPath(mountain, Brush.verticalGradient(listOf(Color(0xFFF5FDFF), Color(0xFFB6E9FF), Color(0xFF70C5F5)), 44f, 65f))
                    drawPath(mountain, white.copy(alpha = .88f), style = Stroke(.85f))
                    drawLine(white.copy(alpha = .8f), Offset(31f, 36f), Offset(47f, 34f), .8f)
                }
                "videos" -> {
                    drawRoundRect(symbolDeep.copy(alpha = .42f), Offset(29f, 25f), Size(43f, 49f), CornerRadius(13f))
                    drawRoundRect(Brush.linearGradient(listOf(Color(0xFFFF8E88), Color(0xFFE43F68))), Offset(27f, 23f), Size(43f, 49f), CornerRadius(13f))
                    val play = Path().apply { moveTo(43f, 35f); lineTo(43f, 61f); quadraticTo(43f, 64f, 47f, 62f); lineTo(63f, 51f); quadraticTo(66f, 49f, 63f, 47f); lineTo(47f, 35f); quadraticTo(43f, 32f, 43f, 35f); close() }
                    drawPath(play, white)
                }
                "audio" -> {
                    val hs = listOf(18f, 30f, 39f, 27f, 34f, 19f)
                    hs.forEachIndexed { i, h ->
                        val x = 25f + i * 9f
                        drawRoundRect(symbolDeep.copy(alpha = .35f), Offset(x, 51f - h / 2f + 2f), Size(5.5f, h), CornerRadius(3f))
                        drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF8AE9FF), Color(0xFF2679E8))), Offset(x, 49f - h / 2f), Size(5.5f, h), CornerRadius(3f))
                    }
                }
                "documents", "document" -> {
                    val page = Path().apply { moveTo(33f, 24f); lineTo(57f, 24f); lineTo(69f, 36f); lineTo(69f, 72f); lineTo(33f, 72f); close() }
                    drawPath(page, Color(0xFFB8CBE0).copy(alpha = .45f))
                    drawPath(page, Brush.linearGradient(listOf(Color.White, Color(0xFFD8E9FA))))
                    drawPath(page, Color(0xFF8AA6C7), style = Stroke(1f))
                    val fold = Path().apply { moveTo(57f, 24f); lineTo(57f, 36f); lineTo(69f, 36f); close() }
                    drawPath(fold, Color(0xFFA8C8E8))
                    repeat(3) { i -> drawRoundRect(Color(0xFF5283B7), Offset(40f, 45f + i * 8f), Size(21f - i * 2f, 2.5f), CornerRadius(2f)) }
                }
                "apks", "apps" -> {
                    drawRoundRect(Color(0xFF087B4B).copy(alpha = .4f), Offset(30f, 27f), Size(42f, 46f), CornerRadius(12f))
                    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF8EF0B7), Color(0xFF21A96B))), Offset(28f, 24f), Size(42f, 46f), CornerRadius(12f))
                    drawCircle(white, 2.2f, Offset(41f, 42f)); drawCircle(white, 2.2f, Offset(57f, 42f))
                    drawArc(white, 15f, 150f, false, Offset(39f, 42f), Size(20f, 18f), style = Stroke(2.4f))
                }
                "settings" -> {
                    val gear = Path().apply {
                        moveTo(46f, 24f); lineTo(54f, 24f); lineTo(57f, 32f); lineTo(64f, 35f)
                        lineTo(72f, 32f); lineTo(77f, 39f); lineTo(72f, 46f); lineTo(73f, 54f)
                        lineTo(78f, 60f); lineTo(73f, 68f); lineTo(64f, 65f); lineTo(57f, 70f)
                        lineTo(54f, 78f); lineTo(46f, 78f); lineTo(43f, 70f); lineTo(36f, 65f)
                        lineTo(27f, 68f); lineTo(22f, 60f); lineTo(27f, 54f); lineTo(26f, 46f)
                        lineTo(21f, 39f); lineTo(26f, 32f); lineTo(35f, 35f); lineTo(43f, 32f); close()
                    }
                    drawPath(gear, Brush.linearGradient(listOf(Color(0xFFE7F3FF), Color(0xFF7F9DBD))))
                    drawPath(gear, white.copy(alpha = .8f), style = Stroke(1f))
                    drawCircle(Color(0xFF557FAE), 12f, Offset(50f, 51f))
                    drawCircle(Color(0xFFDDF0FF), 6f, Offset(50f, 51f))
                }
                else -> {
                    // Generic raised folder glyph for remaining home shortcuts.
                    val folder = Path().apply { moveTo(23f, 37f); lineTo(42f, 37f); lineTo(48f, 43f); lineTo(76f, 43f); lineTo(72f, 68f); quadraticTo(71f, 72f, 67f, 72f); lineTo(29f, 72f); quadraticTo(24f, 72f, 24f, 67f); close() }
                    drawPath(folder, Color(0xFF9B651A).copy(alpha = .35f))
                    drawPath(folder, Brush.verticalGradient(listOf(Color(0xFFFFE9A8), Color(0xFFE6A43C))))
                    drawPath(folder, Color(0xFFFFF4D0), style = Stroke(1f))
                }
            }

            // Final micro highlights on top of the symbol and glass lip.
            drawLine(white.copy(alpha = .78f), Offset(18f, 18f), Offset(24f, 14f), .9f)
            drawCircle(white.copy(alpha = .7f), 1.35f, Offset(77f, 19f))
            drawLine(white.copy(alpha = .42f), Offset(34f, 77f), Offset(65f, 77f), .65f)
        }
    }
}
