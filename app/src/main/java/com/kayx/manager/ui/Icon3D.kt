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
 * Native Compose translation of KayX's 3D Crystal Glass HTML reference.
 * Uses layered translucent glass, optical top sheen, inner bevel and a
 * restrained colored reflection. No per-frame water simulation is used:
 * dense file grids stay smooth and battery-friendly.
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
                val radius = corner.toPx()
                val depth = (size.height * .075f).coerceAtMost(4.dp.toPx())
                val face = Size(size.width, (size.height - depth).coerceAtLeast(0f))
                val top = lerp(color, Color.White, .72f)
                val mid = lerp(color, Color.White, .22f)
                val low = lerp(color, Color.Black, .38f)

                // Thick lower crystal wall and tinted translucent glass face.
                drawRoundRect(
                    Brush.verticalGradient(listOf(low.copy(alpha = .88f), color.copy(alpha = .48f))),
                    Offset(0f, depth), face, CornerRadius(radius)
                )
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = .25f),
                            color.copy(alpha = .25f),
                            lerp(color, Color.Black, .18f).copy(alpha = .34f)
                        ),
                        Offset.Zero, Offset(size.width, face.height)
                    ),
                    Offset.Zero, face, CornerRadius(radius)
                )
                // Optical top gloss and soft internal reflection.
                drawRoundRect(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = .40f), Color.White.copy(alpha = .10f), Color.Transparent),
                        0f, face.height * .70f
                    ),
                    Offset(size.width * .035f, face.height * .035f),
                    Size(size.width * .93f, face.height * .60f),
                    CornerRadius(radius * .84f)
                )
                drawRoundRect(
                    Brush.radialGradient(
                        listOf(color.copy(alpha = .28f), color.copy(alpha = .08f), Color.Transparent),
                        center = Offset(size.width * .5f, face.height * .90f),
                        radius = size.maxDimension * .72f
                    ),
                    Offset.Zero, face, CornerRadius(radius)
                )
                // Bright upper rim, dim lower/right rim and inset bevel.
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(alpha = .82f), Color.White.copy(alpha = .18f), color.copy(alpha = .36f)),
                        Offset.Zero, Offset(size.width, face.height)
                    ),
                    Offset.Zero, face, CornerRadius(radius),
                    style = Stroke((size.minDimension * .035f).coerceAtLeast(1.dp.toPx()))
                )
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(alpha = .42f), Color.White.copy(alpha = .06f), Color.Black.copy(alpha = .20f)),
                        Offset.Zero, Offset(size.width, face.height)
                    ),
                    Offset(size.width * .055f, face.height * .055f),
                    Size(size.width * .89f, face.height * .88f),
                    CornerRadius(radius * .78f),
                    style = Stroke(.8.dp.toPx())
                )
                drawLine(
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = .72f), Color.Transparent)),
                    Offset(size.width * .15f, 1.dp.toPx()),
                    Offset(size.width * .85f, 1.dp.toPx()),
                    strokeWidth = 1.2.dp.toPx()
                )
                drawLine(
                    color.copy(alpha = .60f),
                    Offset(size.width * .20f, face.height - 1.dp.toPx()),
                    Offset(size.width * .80f, face.height - 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .padding(bottom = 3.dp),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/** Crystal-glass icon with specular glyph, soft colored bloom and spring feedback. */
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
        Modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale },
        color = color,
        corner = size * .28f,
        rotationY = rotation
    ) {
        val glyph = size * .53f
        Icon(
            icon, null, Modifier.size(glyph).offset(0.dp, 1.8.dp),
            tint = Color.Black.copy(alpha = .48f)
        )
        Icon(
            icon, contentDescription, Modifier.size(glyph).offset(0.dp, -.4.dp),
            tint = lerp(color, Color.White, .58f)
        )
    }
}
