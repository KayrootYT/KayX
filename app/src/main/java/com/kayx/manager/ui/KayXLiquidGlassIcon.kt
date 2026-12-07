package com.kayx.manager.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kayx.manager.ui.experimental.KayXGlassShaderPrototype

/**
 * Three-plane, professional icon artwork:
 * 1) transmitted scene / optical background,
 * 2) translucent raised symbol body,
 * 3) crisp foreground details.
 *
 * Artwork is intentionally geometric and restrained (not cartoon/mascot art).
 */
@Composable
fun KayXLiquidGlassIcon(
    kind: String,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
    dark: Boolean = false,
    amoled: Boolean = false,
    backdrop: Bitmap? = null,
    artworkRes: Int? = null
) {
    // Home's bundled home3d_* assets are the real volumetric artwork. Render
    // them directly instead of replacing them with the old flat Canvas glyphs.
    // Those assets already contain their own crystal housing and inner object;
    // adding another drawn bezel would create the unwanted double-frame effect.
    if (artworkRes != null) {
        Image(
            painter = painterResource(artworkRes),
            contentDescription = kind,
            modifier = modifier.size(size),
            contentScale = ContentScale.Fit
        )
        return
    }

    val density = LocalDensity.current
    val sizePx = with(density) { size.toPx() }
    val runtimeShader = remember(backdrop, sizePx, tint) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            backdrop != null && !backdrop.isRecycled
        ) runCatching {
            KayXGlassShaderPrototype.create(
                backdrop, sizePx, sizePx, sizePx * .25f, tint, 4.0f
            )
        }.getOrNull() else null
    }
    val shaderPaint = remember(runtimeShader) {
        runtimeShader?.let { Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = it } }
    }

    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 100f
        val sy = this.size.height / 100f
        withTransform({ scale(sx, sy, pivot = Offset.Zero) }) {
            val white = Color.White
            val clear = Color.Transparent
            val isDark = dark || amoled

            // LAYER 1 — optical background. Backdrop is sampled only inside
            // the rounded icon aperture; the surface itself remains translucent.
            if (shaderPaint != null) {
                drawIntoCanvas { canvas ->
                    if (canvas.nativeCanvas.isHardwareAccelerated) {
                        canvas.nativeCanvas.drawRoundRect(
                            7f, 5f, 93f, 91f, 26f, 26f, shaderPaint
                        )
                    }
                }
            }
            drawRoundRect(
                Brush.verticalGradient(
                    listOf(
                        white.copy(alpha = if (isDark) .10f else .16f),
                        white.copy(alpha = if (amoled) .018f else .035f),
                        white.copy(alpha = if (isDark) .055f else .085f)
                    )
                ),
                Offset(7f, 5f), Size(86f, 86f), CornerRadius(26f)
            )
            // Single soft optical edge; deliberately no nested bezel.
            drawRoundRect(
                white.copy(alpha = if (isDark) .22f else .30f),
                Offset(7.8f, 5.8f), Size(84.4f, 84.4f), CornerRadius(25.5f),
                style = Stroke(.7f)
            )

            when (kind.lowercase()) {
                "images", "gallery" -> {
                    // LAYER 2 — two overlapping translucent glass plates.
                    val rear = Path().apply {
                        moveTo(29f, 26f); lineTo(68f, 26f)
                        quadraticTo(73f, 26f, 73f, 31f); lineTo(73f, 62f)
                        quadraticTo(73f, 66f, 68f, 66f); lineTo(33f, 66f)
                        quadraticTo(28f, 66f, 28f, 61f); lineTo(28f, 31f)
                        quadraticTo(28f, 26f, 33f, 26f); close()
                    }
                    drawPath(rear, Brush.linearGradient(
                        listOf(Color(0xFF9BD9FF).copy(alpha=.42f), Color(0xFF287ED5).copy(alpha=.30f)),
                        Offset(28f, 26f), Offset(74f, 66f)
                    ))
                    drawPath(rear, Color(0xFFD9F3FF).copy(alpha=.55f), style=Stroke(.8f))
                    val front = Path().apply {
                        moveTo(22f, 34f); lineTo(63f, 34f)
                        quadraticTo(69f, 34f, 69f, 40f); lineTo(69f, 67f)
                        quadraticTo(69f, 72f, 64f, 72f); lineTo(28f, 72f)
                        quadraticTo(22f, 72f, 22f, 66f); close()
                    }
                    drawPath(front, Brush.linearGradient(
                        listOf(Color(0xFFBDEBFF).copy(alpha=.58f), Color(0xFF2586E7).copy(alpha=.42f), Color(0xFF1556C0).copy(alpha=.38f)),
                        Offset(22f, 34f), Offset(69f, 72f)
                    ))
                    drawPath(front, Color(0xFFE7FAFF).copy(alpha=.66f), style=Stroke(.85f))

                    // LAYER 3 — recognisable landscape artwork, clean and crisp.
                    drawCircle(Color(0xFFFFC85A), 6.1f, Offset(57f, 43f))
                    val mountain = Path().apply {
                        moveTo(27f, 64f); lineTo(40f, 47f); lineTo(48f, 56f)
                        lineTo(56f, 46f); lineTo(66f, 64f); close()
                    }
                    drawPath(mountain, Brush.verticalGradient(
                        listOf(Color(0xFFF8FDFF), Color(0xFFB8E7FF), Color(0xFF67B9EE)), 46f, 65f
                    ))
                    drawPath(mountain, white.copy(alpha=.58f), style=Stroke(.65f))
                    // Fine reflected highlight, not cartoon outlines.
                    drawLine(white.copy(alpha=.34f), Offset(31f, 37f), Offset(46f, 37f), .65f)
                }
                "videos" -> {
                    // LAYER 2 — translucent raised red glass panel.
                    drawRoundRect(
                        Brush.linearGradient(
                            listOf(Color(0xFFFFB6AE).copy(alpha=.72f), Color(0xFFFF6F83).copy(alpha=.60f), Color(0xFFD92F5B).copy(alpha=.56f)),
                            Offset(27f, 23f), Offset(70f, 74f)
                        ),
                        Offset(27f, 23f), Size(43f, 51f), CornerRadius(13f)
                    )
                    drawRoundRect(white.copy(alpha=.52f), Offset(27.7f, 23.7f), Size(41.6f, 49.6f), CornerRadius(12.4f), style=Stroke(.8f))
                    // LAYER 3 — precise foreground play glyph.
                    val play = Path().apply {
                        moveTo(43f, 35f); lineTo(43f, 61f)
                        quadraticTo(43f, 64f, 47f, 62f); lineTo(63f, 51f)
                        quadraticTo(66f, 49f, 63f, 47f); lineTo(47f, 35f)
                        quadraticTo(43f, 32f, 43f, 35f); close()
                    }
                    drawPath(play, white.copy(alpha=.94f))
                    drawLine(white.copy(alpha=.38f), Offset(34f, 28f), Offset(51f, 28f), .65f)
                }
                else -> {
                    // Neutral geometric fallback while bespoke artwork is authored.
                    // Keep this professional and avoid generic cartoon folders.
                    drawRoundRect(
                        tint.copy(alpha=.24f),
                        Offset(27f, 27f), Size(46f, 46f), CornerRadius(12f)
                    )
                    drawRoundRect(
                        tint.copy(alpha=.58f),
                        Offset(27f, 27f), Size(46f, 46f), CornerRadius(12f),
                        style=Stroke(1f)
                    )
                }
            }
        }
    }
}
