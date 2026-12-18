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
import androidx.compose.runtime.staticCompositionLocalOf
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

val LocalIcon3DPressed = staticCompositionLocalOf { false }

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
                // Deliberately no inset face, underprint, or secondary rectangle.
                // The single outer housing is the only glass surface behind the glyph.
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

/**
 * Raised, photorealistic vector glyph shared by every option icon.
 * The shallow offset passes are intentional extrusion/bevel geometry, not a
 * duplicate legacy underprint: one face, one side wall, one specular edge.
 */
@Composable
fun RaisedGlyph3D(
    icon: ImageVector,
    color: Color,
    size: Dp,
    contentDescription: String? = null
) {
    val side = Color(
        red = color.red * .42f,
        green = color.green * .42f,
        blue = color.blue * .42f,
        alpha = color.alpha
    )
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        // Soft cast shadow beneath the extruded symbol.
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.Black.copy(alpha = .34f),
            modifier = Modifier.size(size * .98f).graphicsLayer {
                translationY = size.toPx() * .075f
                translationX = size.toPx() * .012f
                alpha = .82f
            }
        )
        // Coloured extrusion gives the glyph a visible side wall.
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = side,
            modifier = Modifier.size(size * .96f).graphicsLayer {
                translationY = size.toPx() * .045f
            }
        )
        // Thin upper bevel catches light without creating a white chip.
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = .46f),
            modifier = Modifier.size(size * .94f).graphicsLayer {
                translationX = -size.toPx() * .012f
                translationY = -size.toPx() * .018f
                alpha = .78f
            }
        )
        // Single original-colour face.
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = color,
            modifier = Modifier.size(size * .92f).graphicsLayer {
                translationY = -size.toPx() * .012f
            }
        )
    }
}

@Composable
fun Icon3D(
    icon: ImageVector,
    color: Color,
    size: Dp = 40.dp,
    flip: Boolean = false,
    contentDescription: String? = null,
    pressed: Boolean? = null
) {
    val isPressed = pressed ?: LocalIcon3DPressed.current
    val rotation by animateFloatAsState(
        targetValue = if (flip) 360f else 0f,
        animationSpec = spring(dampingRatio = .72f, stiffness = Spring.StiffnessMedium),
        label = "crystal-glyph-rotation"
    )
    val scale by animateFloatAsState(
        targetValue = if (isPressed) .94f else 1f,
        animationSpec = spring(dampingRatio = .58f, stiffness = Spring.StiffnessHigh),
        label = "crystal-glyph-press"
    )
    Tile3D(
        modifier = Modifier.size(size).graphicsLayer { scaleX = scale; scaleY = scale },
        color = color,
        corner = size * .29f,
        rotationY = rotation,
        pressed = isPressed
    ) {
        RaisedGlyph3D(
            icon = icon,
            color = color,
            size = size * .56f,
            contentDescription = contentDescription
        )
    }
}
