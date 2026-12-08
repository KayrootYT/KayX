package com.kayx.manager.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Single-source Crystal Glass tile.
 * The old stacked enamel/underprint renderer is intentionally removed:
 * one clear housing, one foreground artwork layer, optical rim and water caustic.
 */
@Composable
fun Tile3D(
    modifier: Modifier,
    color: Color,
    corner: Dp = 11.dp,
    rotationY: Float = 0f,
    pressed: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = .72f, stiffness = Spring.StiffnessMedium),
        label = "crystal-glass-press"
    )
    val wave by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = .82f, stiffness = Spring.StiffnessLow),
        label = "crystal-water-wave"
    )
    Box(
        modifier
            .graphicsLayer {
                this.rotationY = rotationY + press * 1.4f
                translationY = press * 2.2.dp.toPx()
                scaleX = 1f - press * .035f
                scaleY = 1f - press * .035f
                cameraDistance = 20f * density
            }
            .shadow(5.dp, androidx.compose.foundation.shape.RoundedCornerShape(corner), clip = false)
            .drawBehind {
                val w = size.width
                val h = size.height
                val r = corner.toPx().coerceAtMost(size.minDimension * .34f)
                val depth = (size.minDimension * .075f).coerceAtMost(3.5.dp.toPx())
                val faceH = h - depth

                // Clear body and narrow extruded side wall; no category-coloured fill.
                drawRoundRect(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(.075f), Color.White.copy(.025f), Color(0xFF718096).copy(.045f))
                    ),
                    topLeft = Offset(0f, depth * .35f),
                    size = androidx.compose.ui.geometry.Size(w, h - depth * .35f),
                    cornerRadius = CornerRadius(r)
                )
                drawRoundRect(
                    Brush.radialGradient(
                        colors = listOf(Color.White.copy(.10f), Color.White.copy(.025f), Color.Transparent),
                        center = Offset(w * .22f, faceH * .10f),
                        radius = size.maxDimension * .90f
                    ),
                    size = androidx.compose.ui.geometry.Size(w, faceH),
                    cornerRadius = CornerRadius(r)
                )
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(.065f), Color.Transparent, Color.Black.copy(.035f)),
                        start = Offset.Zero,
                        end = Offset(w, faceH)
                    ),
                    size = androidx.compose.ui.geometry.Size(w, faceH),
                    cornerRadius = CornerRadius(r)
                )

                // Icon-colour caustic reflection inside the transparent glass.
                val glow = .17f + .20f * press
                drawRoundRect(
                    Brush.radialGradient(
                        listOf(color.copy(alpha = glow), color.copy(alpha = glow * .42f), Color.Transparent),
                        center = Offset(w * .50f, faceH * (.98f - .27f * wave)),
                        radius = w * (.50f + .12f * wave)
                    ),
                    size = androidx.compose.ui.geometry.Size(w, faceH),
                    cornerRadius = CornerRadius(r)
                )
                // Expanding water ring is animated only while the tile is pressed.
                if (wave > .015f) {
                    val radius = size.minDimension * (.16f + wave * .43f)
                    drawCircle(
                        Color.White.copy(alpha = .20f * (1f - wave)),
                        radius = radius,
                        center = Offset(w * .5f, faceH * .48f),
                        style = Stroke(width = (1.2f * density).coerceAtLeast(.7f))
                    )
                }

                // Polished outer and inner optical rims.
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(.88f), Color.White.copy(.22f), Color.White.copy(.54f)),
                        start = Offset.Zero,
                        end = Offset(w, faceH)
                    ),
                    size = androidx.compose.ui.geometry.Size(w, faceH),
                    cornerRadius = CornerRadius(r),
                    style = Stroke((size.minDimension * .022f).coerceAtLeast(.8.dp.toPx()))
                )
                drawRoundRect(
                    Color.White.copy(.30f),
                    topLeft = Offset(w * .055f, faceH * .055f),
                    size = androidx.compose.ui.geometry.Size(w * .89f, faceH * .86f),
                    cornerRadius = CornerRadius(r * .78f),
                    style = Stroke((size.minDimension * .010f).coerceAtLeast(.5.dp.toPx()))
                )
                drawLine(
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(.86f), Color.White.copy(.20f), Color.Transparent)),
                    Offset(w * .18f, depth * .6f),
                    Offset(w * .82f, depth * .6f),
                    strokeWidth = (size.minDimension * .022f).coerceAtLeast(.8.dp.toPx())
                )
                drawLine(
                    Brush.horizontalGradient(listOf(Color.Transparent, color.copy(.25f + .38f * press), Color.Transparent)),
                    Offset(w * .24f, faceH - 1.dp.toPx()),
                    Offset(w * .76f, faceH - 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .padding(bottom = 2.dp),
        contentAlignment = Alignment.Center,
        content = content
    )
}

@Composable
fun Icon3D(
    icon: ImageVector,
    color: Color,
    size: Dp = 40.dp,
    flip: Boolean = false,
    contentDescription: String? = null,
    pressed: Boolean = false
) {
    val rotation by animateFloatAsState(
        targetValue = if (flip) 360f else 0f,
        animationSpec = spring(dampingRatio = .72f, stiffness = Spring.StiffnessMedium),
        label = "crystal-glyph-rotation"
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed) .94f else 1f,
        animationSpec = spring(dampingRatio = .58f, stiffness = Spring.StiffnessHigh),
        label = "crystal-glyph-press"
    )
    Tile3D(
        modifier = Modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale },
        color = color,
        corner = size * .29f,
        rotationY = rotation,
        pressed = pressed
    ) {
        // Exactly one symbol layer: no offset duplicate, shadow copy or legacy enamel.
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = color,
            modifier = Modifier.size(size * .54f)
        )
    }
}
