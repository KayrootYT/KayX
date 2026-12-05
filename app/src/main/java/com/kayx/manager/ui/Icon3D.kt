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
import com.kayx.manager.data.settings.SettingsStore
import com.kayx.manager.data.settings.ThemeMode

/**
 * Clear crystal housing with a colored inner glyph and a refracted color
 * reflection on the lower glass. Pressing lifts the reflection upward.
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
    val transparentMode = SettingsStore.themeMode == ThemeMode.TRANSPARENT
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = .72f, stiffness = Spring.StiffnessMedium),
        label = "crystal-reflection-press"
    )
    Box(
        modifier
            .graphicsLayer { this.rotationY = rotationY; cameraDistance = 18f * density }
            .drawBehind {
                val w = size.width
                val h = size.height
                val r = corner.toPx().coerceAtMost(size.minDimension * .34f)
                val depth = (size.minDimension * .105f).coerceAtMost(4.5.dp.toPx())
                val faceH = (h - depth).coerceAtLeast(0f)
                val face = Size(w, faceH)
                val clear = Color.White
                val edge = Color(0xFF9CB7D4)

                // Transparent extruded glass sidewall: neutral, never category-filled.
                drawRoundRect(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(if (transparentMode) .28f else .42f), Color(0xFFB8C8DD).copy(if (transparentMode) .12f else .18f), Color(0xFF16243A).copy(if (transparentMode) .16f else .26f))
                    ),
                    Offset(0f, depth * .36f), Size(w, h - depth * .36f), CornerRadius(r)
                )
                drawRoundRect(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(if (transparentMode) .58f else .78f), Color.White.copy(if (transparentMode) .18f else .25f), edge.copy(if (transparentMode) .14f else .20f))
                    ),
                    Offset(.5.dp.toPx(), depth * .48f),
                    Size(w - 1.dp.toPx(), h - depth * .48f),
                    CornerRadius(r),
                    style = Stroke((size.minDimension * .026f).coerceAtLeast(1.dp.toPx()))
                )

                // Clear optical face; subtle white reflections only.
                drawRoundRect(
                    Brush.radialGradient(
                        listOf(Color.White.copy(if (transparentMode) .18f else .27f), Color.White.copy(if (transparentMode) .05f else .085f), Color.Transparent),
                        center = Offset(w * .20f, faceH * .08f), radius = size.maxDimension * .92f
                    ),
                    Offset.Zero, face, CornerRadius(r)
                )
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(if (transparentMode) .08f else .13f), Color.Transparent, Color.White.copy(.025f)),
                        Offset.Zero, Offset(w, faceH)
                    ),
                    Offset.Zero, face, CornerRadius(r)
                )

                // Inner icon's category color refracts onto the lower glass.
                // On press the caustic moves upward and becomes a little brighter.
                val reflectionY = faceH * (.98f - .34f * press)
                val reflectionRadius = w * (.48f + .22f * press)
                val reflectionAlpha = .22f + .23f * press
                drawRoundRect(
                    Brush.radialGradient(
                        listOf(
                            color.copy(alpha = reflectionAlpha),
                            color.copy(alpha = reflectionAlpha * .48f),
                            color.copy(alpha = .025f),
                            Color.Transparent
                        ),
                        center = Offset(w * .50f, reflectionY),
                        radius = reflectionRadius
                    ),
                    Offset.Zero, face, CornerRadius(r)
                )
                // A soft upward streak makes the reflection visibly travel when pressed.
                if (press > .01f) {
                    drawRoundRect(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            .48f to color.copy(alpha = .04f + .10f * press),
                            1f to color.copy(alpha = .18f * press),
                            startY = faceH * (.46f - .20f * press),
                            endY = faceH
                        ),
                        Offset(w * .20f, faceH * (.52f - .20f * press)),
                        Size(w * .60f, faceH * (.47f + .18f * press)),
                        CornerRadius(r * .65f)
                    )
                }

                // Polished double bevel, neutral clear glass.
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(if (transparentMode) .72f else .92f), Color.White.copy(.22f), edge.copy(.26f)),
                        Offset.Zero, Offset(w, faceH)
                    ),
                    Offset.Zero, face, CornerRadius(r),
                    style = Stroke((size.minDimension * .027f).coerceAtLeast(.9.dp.toPx()))
                )
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(.54f), Color.White.copy(.08f), Color.Black.copy(.16f)),
                        Offset.Zero, Offset(w, faceH)
                    ),
                    Offset(w * .055f, faceH * .055f), Size(w * .89f, faceH * .86f),
                    CornerRadius(r * .78f),
                    style = Stroke((size.minDimension * .012f).coerceAtLeast(.55.dp.toPx()))
                )
                drawLine(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, Color.White.copy(.92f), Color.White.copy(.22f), Color.Transparent)
                    ),
                    Offset(w * .17f, 1.dp.toPx()), Offset(w * .83f, 1.dp.toPx()),
                    strokeWidth = (size.minDimension * .024f).coerceAtLeast(.8.dp.toPx())
                )
                drawLine(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, color.copy(.35f + .45f * press), Color.White.copy(.38f), Color.Transparent)
                    ),
                    Offset(w * .20f, faceH - 1.dp.toPx()), Offset(w * .80f, faceH - 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )

                // Tiny clear-glass droplets, white specular points.
                val bead = (size.minDimension * .026f).coerceIn(1.1.dp.toPx(), 2.1.dp.toPx())
                listOf(
                    Offset(w * .79f, faceH * .23f) to 1f,
                    Offset(w * .22f, faceH * .77f) to .78f,
                    Offset(w * .84f, faceH * .72f) to .62f
                ).forEach { (p, a) ->
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Color.White.copy(.90f * a), Color.White.copy(.18f * a), Color.Transparent),
                            center = Offset(p.x - bead * .24f, p.y - bead * .28f), radius = bead * 2.1f
                        ),
                        bead * 1.8f, p
                    )
                    drawCircle(Color.White.copy(.88f * a), bead * .38f, Offset(p.x - bead * .30f, p.y - bead * .34f))
                }
            }
            .padding(bottom = 3.dp),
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
        animationSpec = spring(dampingRatio = .68f, stiffness = Spring.StiffnessMedium),
        label = "kayx-crystal-icon-rotation"
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed) .94f else if (flip) .92f else 1f,
        animationSpec = spring(dampingRatio = .52f, stiffness = Spring.StiffnessHigh),
        label = "kayx-crystal-icon-scale"
    )
    Tile3D(
        modifier = Modifier
            .size(size)
            .shadow(
                elevation = size * .24f,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(size * .34f),
                clip = false,
                ambientColor = Color.White.copy(alpha = .13f),
                spotColor = Color.Black.copy(alpha = .26f)
            )
            .graphicsLayer { scaleX = scale; scaleY = scale },
        color = color,
        corner = size * .34f,
        rotationY = rotation,
        pressed = pressed
    ) {
        val glyph = size * .62f
        val dark = lerp(color, Color(0xFF071326), .48f)
        val mid = lerp(color, Color.White, .10f)
        val bright = lerp(color, Color.White, .40f)

        // Colored enamel symbol; its color is the source of the glass reflection.
        Box(
            Modifier.size(glyph * 1.58f).drawBehind {
                drawCircle(
                    Brush.radialGradient(
                        listOf(color.copy(.28f), color.copy(.10f), Color.Transparent),
                        radius = size.toPx() * (.48f + if (pressed) .10f else 0f)
                    )
                )
            }
        )
        Icon(icon, null, Modifier.size(glyph).offset(1.1.dp, 2.6.dp), tint = Color.Black.copy(.40f))
        Icon(icon, null, Modifier.size(glyph).offset(.65.dp, 1.6.dp), tint = dark)
        Icon(icon, null, Modifier.size(glyph).offset(.2.dp, .7.dp), tint = mid)
        Icon(icon, null, Modifier.size(glyph), tint = bright)
        Icon(icon, contentDescription, Modifier.size(glyph).offset(-.35.dp, -.55.dp), tint = Color.White.copy(.48f))
    }
}
