package com.kayx.manager.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Native Compose translation of the supplied 12.html crystal tile:
 * a transparent frosted face, visibly stepped glass sidewall, polished
 * double bevel, caustic lower reflection, tiny water beads and a raised glyph.
 * All artwork is drawn by Compose; no WebView, shader or continuous animation.
 */
@Composable
fun Tile3D(
    modifier: Modifier,
    color: Color,
    corner: Dp = 11.dp,
    rotationY: Float = 0f,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier
            .graphicsLayer { this.rotationY = rotationY; cameraDistance = 18f * density }
            .drawBehind {
                val w = size.width
                val h = size.height
                val r = corner.toPx().coerceAtMost(size.minDimension * .34f)
                val depth = (size.minDimension * .105f).coerceAtMost(4.5.dp.toPx())
                val faceHeight = (h - depth).coerceAtLeast(0f)
                val face = Size(w, faceHeight)
                val black = Color(0xFF06111D)
                val sideDeep = lerp(color, black, .68f)
                val sideMid = lerp(color, black, .34f)

                // Extruded crystal slab: bright shoulder, tinted side wall and dark foot.
                drawRoundRect(
                    Brush.verticalGradient(
                        listOf(lerp(color, Color.White, .52f), sideMid, sideDeep)
                    ),
                    topLeft = Offset(0f, depth * .42f),
                    size = Size(w, h - depth * .42f),
                    cornerRadius = CornerRadius(r)
                )
                drawRoundRect(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(.58f), color.copy(.40f), sideDeep.copy(.94f))
                    ),
                    topLeft = Offset(.5.dp.toPx(), depth * .55f),
                    size = Size(w - 1.dp.toPx(), h - depth * .55f),
                    cornerRadius = CornerRadius(r),
                    style = Stroke((size.minDimension * .026f).coerceAtLeast(1.dp.toPx()))
                )

                // Frosted clear-glass face with a soft upper-left reflection.
                drawRoundRect(
                    Brush.radialGradient(
                        listOf(Color.White.copy(.43f), Color.White.copy(.15f), color.copy(.09f), Color.Transparent),
                        center = Offset(w * .22f, faceHeight * .10f),
                        radius = size.maxDimension * .92f
                    ),
                    Offset.Zero, face, CornerRadius(r)
                )
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(.22f), Color.White.copy(.065f), color.copy(.16f)),
                        Offset.Zero, Offset(w, faceHeight)
                    ),
                    Offset.Zero, face, CornerRadius(r)
                )

                // Broad curved specular sheen, like the highlight on the HTML glass tile.
                drawRoundRect(
                    Brush.radialGradient(
                        listOf(Color.White.copy(.56f), Color.White.copy(.18f), Color.Transparent),
                        center = Offset(w * .50f, faceHeight * .025f),
                        radius = w * .78f
                    ),
                    Offset(w * .035f, faceHeight * .025f),
                    Size(w * .93f, faceHeight * .48f),
                    CornerRadius(r * .88f)
                )

                // Blue/cyan caustic pool near the lower edge; neutral colors remain glassy.
                drawRoundRect(
                    Brush.radialGradient(
                        listOf(color.copy(.40f), color.copy(.17f), Color.Transparent),
                        center = Offset(w * .54f, faceHeight * .98f),
                        radius = w * .78f
                    ),
                    Offset.Zero, face, CornerRadius(r)
                )

                // Polished outside rim and inner optical bevel.
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(.92f), Color.White.copy(.34f), color.copy(.54f)),
                        Offset.Zero, Offset(w, faceHeight)
                    ),
                    Offset.Zero, face, CornerRadius(r),
                    style = Stroke((size.minDimension * .027f).coerceAtLeast(.9.dp.toPx()))
                )
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(.58f), Color.White.copy(.12f), Color.Black.copy(.28f)),
                        Offset.Zero, Offset(w, faceHeight)
                    ),
                    Offset(w * .055f, faceHeight * .055f),
                    Size(w * .89f, faceHeight * .86f),
                    CornerRadius(r * .78f),
                    style = Stroke((size.minDimension * .012f).coerceAtLeast(.55.dp.toPx()))
                )

                // Thin top-edge reflection and lower refracted edge.
                drawLine(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, Color.White.copy(.90f), Color.White.copy(.24f), Color.Transparent)
                    ),
                    Offset(w * .17f, 1.dp.toPx()), Offset(w * .83f, 1.dp.toPx()),
                    strokeWidth = (size.minDimension * .024f).coerceAtLeast(.8.dp.toPx())
                )
                drawLine(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, color.copy(.82f), Color.White.copy(.30f), Color.Transparent)
                    ),
                    Offset(w * .20f, faceHeight - 1.dp.toPx()),
                    Offset(w * .80f, faceHeight - 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )

                // Three tiny raised water beads with bright specular pinpoints.
                val beadRadius = (size.minDimension * .026f).coerceIn(1.1.dp.toPx(), 2.1.dp.toPx())
                listOf(
                    Offset(w * .79f, faceHeight * .23f) to 1f,
                    Offset(w * .22f, faceHeight * .77f) to .78f,
                    Offset(w * .84f, faceHeight * .72f) to .62f
                ).forEach { (point, opacity) ->
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Color.White.copy(.92f * opacity), color.copy(.34f * opacity), Color.Transparent),
                            center = Offset(point.x - beadRadius * .24f, point.y - beadRadius * .28f),
                            radius = beadRadius * 2.1f
                        ),
                        radius = beadRadius * 1.8f,
                        center = point
                    )
                    drawCircle(
                        Color.White.copy(.88f * opacity),
                        radius = beadRadius * .38f,
                        center = Offset(point.x - beadRadius * .30f, point.y - beadRadius * .34f)
                    )
                }
            }
            .padding(bottom = 3.dp),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/**
 * Shared crystal housing + raised enamel glyph. Existing semantic ImageVectors
 * stay intact, so file types and navigation retain their current meanings.
 */
@Composable
fun Icon3D(
    icon: ImageVector,
    color: Color,
    size: Dp = 40.dp,
    flip: Boolean = false,
    contentDescription: String? = null
) {
    val rotation by animateFloatAsState(
        targetValue = if (flip) 360f else 0f,
        animationSpec = spring(dampingRatio = .68f, stiffness = Spring.StiffnessMedium),
        label = "kayx-crystal-icon-rotation"
    )
    val scale by animateFloatAsState(
        targetValue = if (flip) .92f else 1f,
        animationSpec = spring(dampingRatio = .52f, stiffness = Spring.StiffnessHigh),
        label = "kayx-crystal-icon-scale"
    )
    Tile3D(
        modifier = Modifier
            .size(size)
            .shadow(
                elevation = size * .24f,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(size * .28f),
                clip = false,
                ambientColor = color.copy(alpha = .12f),
                spotColor = Color.Black.copy(alpha = .30f)
            )
            .graphicsLayer { scaleX = scale; scaleY = scale },
        color = color,
        corner = size * .28f,
        rotationY = rotation
    ) {
        val glyph = size * .62f
        val dark = lerp(color, Color(0xFF06111D), .66f)
        val mid = lerp(color, Color.White, .14f)
        val bright = lerp(color, Color.White, .80f)

        // A restrained refractive halo behind the raised enamel symbol.
        Box(
            Modifier
                .size(glyph * 1.52f)
                .drawBehind {
                    drawCircle(
                        Brush.radialGradient(
                            listOf(color.copy(.38f), color.copy(.14f), Color.Transparent),
                            radius = size.toPx() * .52f
                        )
                    )
                }
        )
        Icon(icon, null, Modifier.size(glyph).offset(1.25.dp, 2.8.dp), tint = Color.Black.copy(.62f))
        Icon(icon, null, Modifier.size(glyph).offset(.75.dp, 2.dp), tint = dark)
        Icon(icon, null, Modifier.size(glyph).offset(.25.dp, 1.dp), tint = mid)
        Icon(icon, null, Modifier.size(glyph), tint = bright)
        Icon(
            icon,
            contentDescription,
            Modifier.size(glyph).offset(-.45.dp, -.65.dp),
            tint = Color.White.copy(.64f)
        )
    }
}
