package com.kayx.manager.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
 * KayX's native, code-drawn Liquid Glass tile.
 *
 * Each surface is built in separate drawing passes: ambient shadow, colored
 * substrate, translucent raised layer, specular edge, top reflection, then
 * a category-specific sculpted symbol. No bitmap sheet or runtime blur is used.
 */
@Composable
fun KayXLiquidGlassIcon(
    kind: String,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
    dark: Boolean = false
) {
    Canvas(modifier = modifier.size(size)) {
        val sx = this.size.width / 100f
        val sy = this.size.height / 100f
        withTransform({ scale(sx, sy, pivot = Offset.Zero) }) {
            val base = tint
            val pale = Color(0xFFF9FCFF)
            val white = Color.White

            // 1. Soft contact shadow and lower glass bevel.
            drawRoundRect(
                brush = Brush.verticalGradient(
                    listOf(base.copy(alpha = .20f), base.copy(alpha = .07f), Color.Transparent)
                ),
                topLeft = Offset(8f, 12f),
                size = Size(84f, 82f),
                cornerRadius = CornerRadius(25f)
            )
            drawRoundRect(
                color = base.copy(alpha = .38f),
                topLeft = Offset(9f, 7f),
                size = Size(82f, 84f),
                cornerRadius = CornerRadius(25f)
            )

            // 2. Main colored optical-glass body with a deep lower edge.
            drawRoundRect(
                brush = Brush.linearGradient(
                    colors = listOf(
                        tint.copy(alpha = if (dark) .92f else .98f),
                        tint.copy(red = (tint.red * .82f).coerceIn(0f, 1f),
                            green = (tint.green * .82f).coerceIn(0f, 1f),
                            blue = (tint.blue * .90f).coerceIn(0f, 1f), alpha = .98f),
                        Color(0xFF171A38).copy(alpha = .18f)
                    ),
                    start = Offset(20f, 7f),
                    end = Offset(78f, 94f)
                ),
                topLeft = Offset(8f, 5f),
                size = Size(84f, 84f),
                cornerRadius = CornerRadius(25f)
            )

            // 3. Inner translucent face; this creates the layered resin/glass look.
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        white.copy(alpha = if (dark) .24f else .34f),
                        pale.copy(alpha = .10f),
                        Color.Transparent
                    ),
                    startY = 7f,
                    endY = 85f
                ),
                topLeft = Offset(11f, 8f),
                size = Size(78f, 77f),
                cornerRadius = CornerRadius(22f)
            )

            // 4. Fine refractive rim and lower colored edge.
            drawRoundRect(
                color = white.copy(alpha = .56f),
                topLeft = Offset(8.8f, 5.8f),
                size = Size(82.4f, 82.4f),
                cornerRadius = CornerRadius(25f),
                style = Stroke(width = 1.15f)
            )
            drawRoundRect(
                color = white.copy(alpha = .18f),
                topLeft = Offset(12f, 9f),
                size = Size(76f, 75f),
                cornerRadius = CornerRadius(21f),
                style = Stroke(width = .75f)
            )

            // 5. Broad soft specular reflection across the upper glass.
            val reflection = Path().apply {
                moveTo(25f, 8f)
                cubicTo(39f, 4f, 67f, 5f, 81f, 15f)
                cubicTo(68f, 22f, 40f, 22f, 19f, 17f)
                cubicTo(17f, 13f, 20f, 10f, 25f, 8f)
                close()
            }
            drawPath(
                reflection,
                Brush.linearGradient(
                    listOf(white.copy(alpha = .34f), white.copy(alpha = .07f), Color.Transparent),
                    start = Offset(35f, 5f),
                    end = Offset(50f, 26f)
                )
            )

            // 6. Category-specific raised symbol, assembled from simple 3D-like layers.
            when (kind.lowercase()) {
                "images", "gallery" -> {
                    drawRoundRect(white.copy(alpha = .30f), Offset(23f, 27f), Size(48f, 43f), CornerRadius(10f))
                    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFBCEBFF), Color(0xFF4C9CEB))),
                        Offset(27f, 23f), Size(46f, 42f), CornerRadius(9f))
                    drawCircle(Color(0xFFFFE6A4), 6f, Offset(61f, 34f))
                    val mountain = Path().apply {
                        moveTo(30f, 61f); lineTo(43f, 43f); lineTo(51f, 52f)
                        lineTo(58f, 45f); lineTo(71f, 62f); close()
                    }
                    drawPath(mountain, Brush.verticalGradient(listOf(Color.White, Color(0xFFB6E7FF))))
                    drawPath(mountain, Color.White.copy(alpha = .75f), style = Stroke(1f))
                }
                "videos" -> {
                    drawCircle(white.copy(alpha = .18f), 27f, Offset(50f, 49f))
                    drawCircle(white.copy(alpha = .22f), 23f, Offset(50f, 46f), style = Stroke(2f))
                    val play = Path().apply {
                        moveTo(43f, 32f); cubicTo(41f, 30f, 38f, 32f, 38f, 36f)
                        lineTo(38f, 64f); cubicTo(38f, 68f, 41f, 70f, 44f, 67f)
                        lineTo(66f, 53f); cubicTo(69f, 51f, 69f, 48f, 66f, 46f); close()
                    }
                    drawPath(play, Brush.linearGradient(listOf(white, Color(0xFFD8F0FF))))
                }
                "audio" -> {
                    val heights = listOf(17f, 29f, 40f, 25f, 34f, 19f)
                    heights.forEachIndexed { i, h ->
                        drawRoundRect(white.copy(alpha = .22f), Offset(24f + i * 9f, 50f - h / 2f + 2f), Size(5f, h), CornerRadius(3f))
                        drawRoundRect(Brush.verticalGradient(listOf(white, Color(0xFFC8EFFF))), Offset(24f + i * 9f, 48f - h / 2f), Size(5f, h), CornerRadius(3f))
                    }
                }
                "documents", "document" -> {
                    val page = Path().apply {
                        moveTo(32f, 25f); lineTo(57f, 25f); lineTo(69f, 37f)
                        lineTo(69f, 70f); quadraticTo(69f, 74f, 65f, 74f)
                        lineTo(35f, 74f); quadraticTo(31f, 74f, 31f, 70f); lineTo(31f, 29f); close()
                    }
                    drawPath(page, white.copy(alpha = .26f))
                    drawPath(page, Brush.linearGradient(listOf(Color.White, Color(0xFFD7EFFF))))
                    val fold = Path().apply { moveTo(57f, 25f); lineTo(57f, 37f); lineTo(69f, 37f); close() }
                    drawPath(fold, Color(0xFF9BCBF4))
                    repeat(3) { i -> drawRoundRect(Color(0xFF6E9BCB).copy(alpha = .62f), Offset(40f, 46f + i * 8f), Size(20f - i * 2f, 2.8f), CornerRadius(2f)) }
                }
                "apks", "apps" -> {
                    drawRoundRect(white.copy(alpha = .30f), Offset(27f, 28f), Size(46f, 44f), CornerRadius(12f))
                    drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFB9F2D2), Color(0xFF35B979))), Offset(29f, 25f), Size(42f, 43f), CornerRadius(11f))
                    drawCircle(white, 2.3f, Offset(42f, 43f)); drawCircle(white, 2.3f, Offset(58f, 43f))
                    drawLine(white.copy(alpha = .9f), Offset(39f, 31f), Offset(34f, 24f), 2f)
                    drawLine(white.copy(alpha = .9f), Offset(61f, 31f), Offset(66f, 24f), 2f)
                    repeat(4) { i -> drawRoundRect(white.copy(alpha = .75f), Offset(37f + (i % 2) * 15f, 54f + (i / 2) * 7f), Size(10f, 3f), CornerRadius(2f)) }
                }
                "archives", "folder", "whatsapp", "screenshots", "downloads", "recorder", "bluetooth" -> {
                    if (kind.lowercase() == "whatsapp") {
                        drawCircle(white.copy(alpha = .22f), 26f, Offset(50f, 49f))
                        drawCircle(Brush.linearGradient(listOf(Color(0xFFB8FFD6), Color(0xFF35C77A))), 22f, Offset(50f, 46f))
                        drawCircle(white, 13f, Offset(50f, 46f), style = Stroke(4f))
                        drawLine(white, Offset(44f, 56f), Offset(40f, 62f), 4f)
                    } else if (kind.lowercase() == "downloads") {
                        drawLine(white.copy(alpha = .4f), Offset(50f, 29f), Offset(50f, 61f), 11f)
                        drawLine(white, Offset(50f, 27f), Offset(50f, 58f), 7f)
                        val arrow = Path().apply { moveTo(34f, 49f); lineTo(50f, 67f); lineTo(66f, 49f) }
                        drawPath(arrow, Color.White, style = Stroke(7f, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                    } else if (kind.lowercase() == "bluetooth") {
                        val p = Path().apply { moveTo(49f, 23f); lineTo(65f, 38f); lineTo(37f, 62f); moveTo(49f, 23f); lineTo(49f, 76f); lineTo(65f, 61f); lineTo(37f, 38f) }
                        drawPath(p, white, style = Stroke(6f, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                    } else if (kind.lowercase() == "recorder") {
                        drawRoundRect(Brush.verticalGradient(listOf(white, Color(0xFFB8D9F4))), Offset(40f, 25f), Size(20f, 37f), CornerRadius(10f))
                        drawArc(white, 0f, 180f, false, Offset(31f, 37f), Size(38f, 35f), style = Stroke(5f))
                        drawLine(white, Offset(50f, 72f), Offset(50f, 78f), 4f)
                        drawLine(white, Offset(39f, 78f), Offset(61f, 78f), 4f)
                    } else if (kind.lowercase() == "screenshots") {
                        drawRoundRect(white.copy(alpha = .25f), Offset(26f, 27f), Size(48f, 45f), CornerRadius(9f), style = Stroke(5f))
                        drawCircle(white, 10f, Offset(50f, 49f), style = Stroke(4f))
                    } else {
                        val folder = Path().apply {
                            moveTo(22f, 35f); lineTo(42f, 35f); lineTo(48f, 42f); lineTo(76f, 42f)
                            quadraticTo(80f, 42f, 80f, 47f); lineTo(75f, 69f)
                            quadraticTo(74f, 73f, 69f, 73f); lineTo(28f, 73f)
                            quadraticTo(23f, 73f, 23f, 68f); close()
                        }
                        drawPath(folder, white.copy(alpha = .25f))
                        drawPath(folder, Brush.verticalGradient(listOf(Color(0xFFFFE7A6), Color(0xFFE5A33B))))
                        drawRoundRect(white.copy(alpha = .48f), Offset(24f, 42f), Size(51f, 3f), CornerRadius(2f))
                    }
                }
                "tags" -> {
                    val p = Path().apply { moveTo(27f, 34f); lineTo(58f, 28f); lineTo(75f, 46f); lineTo(49f, 72f); lineTo(27f, 50f); close() }
                    drawPath(p, Brush.linearGradient(listOf(Color(0xFFE8D7FF), Color(0xFF9B6BEE))))
                    drawCircle(white, 4f, Offset(57f, 42f))
                }
                "private space" -> {
                    val shield = Path().apply { moveTo(50f, 23f); lineTo(72f, 32f); lineTo(69f, 55f); quadraticTo(66f, 69f, 50f, 77f); quadraticTo(34f, 69f, 31f, 55f); lineTo(28f, 32f); close() }
                    drawPath(shield, Brush.linearGradient(listOf(Color(0xFFD8C7FF), Color(0xFF8064D9))))
                    drawRoundRect(white, Offset(42f, 44f), Size(16f, 14f), CornerRadius(4f))
                    drawArc(white, 180f, 180f, false, Offset(42f, 35f), Size(16f, 20f), style = Stroke(4f))
                }
                "settings" -> {
                    drawCircle(white.copy(alpha = .20f), 26f, Offset(50f, 49f))
                    for (i in 0 until 8) {
                        val a = Math.toRadians(i * 45.0)
                        val x = 50f + kotlin.math.cos(a).toFloat() * 27f
                        val y = 49f + kotlin.math.sin(a).toFloat() * 27f
                        drawRoundRect(white, Offset(x - 5f, y - 5f), Size(10f, 10f), CornerRadius(3f))
                    }
                    drawCircle(Brush.linearGradient(listOf(white, Color(0xFFB9D9FF))), 18f, Offset(50f, 49f))
                    drawCircle(tint, 7f, Offset(50f, 49f))
                }
                "storage" -> {
                    drawRoundRect(Brush.verticalGradient(listOf(white, Color(0xFFB5D8F5))), Offset(25f, 32f), Size(50f, 39f), CornerRadius(10f))
                    drawRoundRect(tint.copy(alpha = .35f), Offset(30f, 39f), Size(40f, 4f), CornerRadius(2f))
                    repeat(3) { i -> drawCircle(Color(0xFF438BC5), 2.5f, Offset(39f + i * 11f, 59f)) }
                }
                "tools" -> {
                    drawRoundRect(Brush.linearGradient(listOf(Color(0xFFFFE8B4), Color(0xFFE7A746))), Offset(26f, 40f), Size(48f, 31f), CornerRadius(8f))
                    drawRoundRect(white, Offset(39f, 28f), Size(22f, 17f), CornerRadius(6f), style = Stroke(5f))
                    drawRoundRect(white.copy(alpha = .75f), Offset(32f, 47f), Size(36f, 4f), CornerRadius(2f))
                }
                else -> {
                    drawCircle(white.copy(alpha = .26f), 23f, Offset(50f, 49f))
                    drawCircle(Brush.linearGradient(listOf(white, Color(0xFFBBDFFF))), 18f, Offset(50f, 46f))
                    drawRoundRect(white.copy(alpha = .65f), Offset(42f, 68f), Size(16f, 3f), CornerRadius(2f))
                }
            }

            // 7. Final pin-point glints on the upper-left edge.
            drawLine(white.copy(alpha = .72f), Offset(19f, 13f), Offset(34f, 9f), 1.2f)
            drawCircle(white.copy(alpha = .55f), 1.6f, Offset(76f, 17f))
        }
    }
}
