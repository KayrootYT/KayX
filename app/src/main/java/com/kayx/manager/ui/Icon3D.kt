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
 * Static crystal tile: layered extrusion, glass face, inner bevel and specular edge.
 * Intentionally has no infinite shimmer so dense file lists stay battery-friendly.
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
                val depth = (size.height * .085f).coerceAtMost(5.dp.toPx())
                val faceHeight = size.height - depth
                val top = lerp(color, Color.White, .48f)
                val base = lerp(color, Color.Black, .24f)
                drawRoundRect(
                    Brush.verticalGradient(listOf(lerp(color, Color.Black, .68f), base)),
                    Offset(0f, depth), Size(size.width, faceHeight), CornerRadius(radius)
                )
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(top, color, lerp(color, Color.Black, .20f)),
                        Offset.Zero, Offset(size.width, faceHeight)
                    ),
                    Offset(0f, 0f), Size(size.width, faceHeight), CornerRadius(radius)
                )
                drawRoundRect(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = .40f), Color.White.copy(alpha = .10f), Color.Transparent),
                        0f, faceHeight * .64f
                    ),
                    Offset(size.width * .045f, faceHeight * .045f),
                    Size(size.width * .91f, faceHeight * .55f), CornerRadius(radius * .82f)
                )
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(alpha = .66f), Color.White.copy(alpha = .10f), color.copy(alpha = .48f)),
                        Offset.Zero, Offset(size.width, faceHeight)
                    ),
                    Offset.Zero, Size(size.width, faceHeight), CornerRadius(radius),
                    style = Stroke((size.minDimension * .022f).coerceAtLeast(1.dp.toPx()))
                )
                drawLine(
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(alpha = .58f), Color.Transparent)),
                    Offset(size.width * .14f, 1.dp.toPx()),
                    Offset(size.width * .86f, 1.dp.toPx()),
                    strokeWidth = 1.2.dp.toPx()
                )
                drawLine(
                    color.copy(alpha = .42f),
                    Offset(size.width * .20f, faceHeight - 1.dp.toPx()),
                    Offset(size.width * .80f, faceHeight - 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .padding(bottom = 3.dp),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/** Dimensional icon with a restrained spring response when selected. */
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
        corner = size * .27f,
        rotationY = rotation
    ) {
        val glyph = size * .52f
        Icon(icon, null, Modifier.size(glyph).offset(0.dp, 1.5.dp), tint = Color.Black.copy(alpha = .34f))
        Icon(icon, contentDescription, Modifier.size(glyph), tint = Color.White)
    }
}
