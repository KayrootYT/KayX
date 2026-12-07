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
    if (artworkRes != null && kind.lowercase() !in setOf("images", "gallery")) {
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
                    // Three-dimensional crystal photo object: raised glass
                    // plates, a visibly extruded mountain form and a glass sun.
                    // The artwork remains coloured in all three appearance modes.
                    val shellTop = if (amoled) Color(0xFF111820) else if (dark) Color(0xFF283746) else Color(0xFFF8FCFF)
                    val shellBottom = if (amoled) Color(0xFF03070B) else if (dark) Color(0xFF101B29) else Color(0xFFEAF5FF)
                    val edge = if (isDark) Color(0xFFBCEBFF) else Color(0xFFFFFFFF)
                    val rearShadow = Path().apply {
                        moveTo(25f, 24f); lineTo(70f, 29f); quadraticTo(76f, 30f, 76f, 36f)
                        lineTo(72f, 69f); quadraticTo(71f, 74f, 65f, 73f)
                        lineTo(29f, 68f); quadraticTo(24f, 67f, 24f, 61f); close()
                    }
                    drawPath(rearShadow, Color(0xFF061B3B).copy(alpha = if (amoled) .46f else .24f))
                    drawPath(rearShadow, Brush.linearGradient(
                        listOf(Color(0xFFBDEBFF).copy(.68f), Color(0xFF397FCB).copy(.56f), Color(0xFF153E87).copy(.62f)),
                        Offset(24f, 24f), Offset(76f, 74f)
                    ))
                    drawPath(rearShadow, edge.copy(alpha = if (isDark) .58f else .78f), style = Stroke(1.1f))
                    // Rear panel bevel and reflected top edge.
                    drawLine(Color.White.copy(alpha = .88f), Offset(31f, 28f), Offset(65f, 32f), 1.1f)
                    drawLine(Color(0xFF53D9FF).copy(alpha = .62f), Offset(27f, 38f), Offset(27f, 59f), 1.2f)

                    val frontShadow = Path().apply {
                        moveTo(20f, 37f); lineTo(62f, 33f); quadraticTo(69f, 33f, 70f, 40f)
                        lineTo(74f, 67f); quadraticTo(75f, 74f, 68f, 75f)
                        lineTo(27f, 79f); quadraticTo(20f, 79f, 19f, 72f); close()
                    }
                    drawPath(frontShadow, Color(0xFF06132B).copy(alpha = if (amoled) .56f else .30f))
                    drawPath(frontShadow, Brush.linearGradient(
                        listOf(
                            Color(0xFFE9FAFF).copy(alpha = if (isDark) .20f else .76f),
                            Color(0xFF8CCFFF).copy(.58f),
                            Color(0xFF2466B8).copy(.72f)
                        ), Offset(18f, 34f), Offset(74f, 79f)
                    ))
                    drawPath(frontShadow, Color(0xFFEAFBFF).copy(alpha = .88f), style = Stroke(1.15f))
                    // Inner optical face, softly lit rather than a flat opaque tile.
                    drawRoundRect(
                        Brush.linearGradient(
                            listOf(Color(0xFFDDF5FF).copy(if (amoled) .18f else if (dark) .30f else .72f),
                                Color(0xFF6DBDFA).copy(.28f), Color(0xFF175FC2).copy(.38f)),
                            Offset(24f, 39f), Offset(72f, 76f)
                        ),
                        Offset(24f, 39f), Size(45f, 35f), CornerRadius(5.5f)
                    )
                    // Golden glass sun: shadow, amber body, bright cap.
                    drawCircle(Color(0xFF9B4D00).copy(.38f), 6.5f, Offset(58.5f, 48.5f))
                    drawCircle(Brush.radialGradient(
                        listOf(Color(0xFFFFF7C5), Color(0xFFFFD65B), Color(0xFFE98B16)),
                        Offset(56.5f, 46.5f), 7.2f
                    ), 6.1f, Offset(57.5f, 47.5f))
                    drawArc(Color.White.copy(.85f), 205f, 115f, false,
                        Offset(53.2f, 43.2f), Size(7.2f, 5.0f), style = Stroke(1.0f))
                    // Mountain extrusion: dark offset side first, then the raised crystal face.
                    val mountainSide = Path().apply {
                        moveTo(25f, 69f); lineTo(39f, 51f); lineTo(47f, 59f)
                        lineTo(57f, 47f); lineTo(70f, 69f); lineTo(70f, 74f)
                        lineTo(25f, 78f); close()
                    }
                    drawPath(mountainSide, Color(0xFF063B8E).copy(.74f))
                    val mountain = Path().apply {
                        moveTo(25f, 69f); lineTo(39f, 49f); lineTo(47f, 58f)
                        lineTo(57f, 45f); lineTo(70f, 69f); close()
                    }
                    drawPath(mountain, Brush.linearGradient(
                        listOf(Color(0xFFBDF8FF), Color(0xFF36B8F5), Color(0xFF1762D0), Color(0xFF092D8D)),
                        Offset(34f, 46f), Offset(61f, 74f)
                    ))
                    drawPath(mountain, Color(0xFFDDFBFF).copy(.94f), style = Stroke(1.0f))
                    // Internal facets give the mountain a cut-glass, volumetric surface.
                    val facet = Path().apply {
                        moveTo(39f, 49f); lineTo(43f, 66f); lineTo(25f, 69f); close()
                    }
                    drawPath(facet, Color(0xFFB9F4FF).copy(.48f))
                    val facet2 = Path().apply {
                        moveTo(47f, 58f); lineTo(57f, 45f); lineTo(57f, 70f); close()
                    }
                    drawPath(facet2, Color(0xFF72D9FF).copy(.52f))
                    drawLine(Color.White.copy(.92f), Offset(39f, 49f), Offset(43f, 54f), .9f)
                    drawLine(Color(0xFF9CEEFF).copy(.78f), Offset(57f, 45f), Offset(66f, 64f), .9f)
                    // Fine specular reflections on the front glass.
                    drawLine(Color.White.copy(alpha = if (amoled) .48f else .82f), Offset(27f, 42f), Offset(43f, 40f), .75f)
                    drawLine(Color(0xFFB6F2FF).copy(.68f), Offset(24f, 73f), Offset(34f, 75f), .8f)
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
