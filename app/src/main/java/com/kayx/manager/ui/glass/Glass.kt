package com.kayx.manager.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.kayx.manager.data.settings.BgStyle
import com.kayx.manager.data.settings.SettingsStore
import com.kayx.manager.data.settings.GlassMaterial
import com.kayx.manager.ui.theme.LocalPalette
import com.kayx.manager.ui.LocalIcon3DPressed

/**
 * KayX Liquid Glass surface system.
 * Background presets remain selectable, but are rendered as static artwork so the
 * scrolling file browser does not need a continuously-running animation.
 */
@Composable
fun Modifier.glassBackground(): Modifier {
    val p = LocalPalette.current
    val style = SettingsStore.bgStyle
    return background(p.bg).drawBehind {
        if (p.amoled || style == BgStyle.OFF) return@drawBehind
        val dim = if (p.dark) 1f else .72f
        when (style) {
            BgStyle.OFF -> Unit
            BgStyle.GLOW -> {
                drawRect(Brush.radialGradient(
                    listOf(p.accent.copy(alpha = .10f * dim), Color.Transparent),
                    center = Offset(size.width * .06f, size.height * .05f), radius = size.width * .95f
                ))
                drawRect(Brush.radialGradient(
                    listOf(p.accent2.copy(alpha = .075f * dim), Color.Transparent),
                    center = Offset(size.width * .98f, size.height * .72f), radius = size.width * .82f
                ))
            }
            BgStyle.AURORA -> {
                drawRect(Brush.radialGradient(
                    listOf(p.accent.copy(alpha = .15f * dim), Color.Transparent),
                    center = Offset(size.width * .18f, size.height * .18f), radius = size.width * .92f
                ))
                drawRect(Brush.radialGradient(
                    listOf(p.accent2.copy(alpha = .13f * dim), Color.Transparent),
                    center = Offset(size.width * .88f, size.height * .62f), radius = size.width * .88f
                ))
                drawRect(Brush.radialGradient(
                    listOf(Color(0xFF54B8C8).copy(alpha = .055f * dim), Color.Transparent),
                    center = Offset(size.width * .48f, size.height * .98f), radius = size.width * .72f
                ))
            }
            BgStyle.ORBS -> {
                val specs = listOf(
                    Offset(size.width * .12f, size.height * .16f) to size.width * .12f,
                    Offset(size.width * .88f, size.height * .30f) to size.width * .17f,
                    Offset(size.width * .26f, size.height * .72f) to size.width * .10f,
                    Offset(size.width * .78f, size.height * .88f) to size.width * .13f
                )
                specs.forEachIndexed { index, (center, radius) ->
                    val c = if (index % 2 == 0) p.accent else p.accent2
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Color.White.copy(alpha = .075f * dim), c.copy(alpha = .10f * dim), Color.Transparent),
                            center = Offset(center.x - radius * .28f, center.y - radius * .32f),
                            radius = radius * 1.7f
                        ),
                        radius = radius,
                        center = center
                    )
                }
            }
            BgStyle.CUBES -> {
                val c = p.accent.copy(alpha = .075f * dim)
                val s = size.width * .10f
                listOf(
                    Offset(size.width * .10f, size.height * .16f),
                    Offset(size.width * .78f, size.height * .36f),
                    Offset(size.width * .22f, size.height * .78f),
                    Offset(size.width * .82f, size.height * .88f)
                ).forEach { point ->
                    drawLine(c, point, Offset(point.x + s, point.y + s * .58f), strokeWidth = 1.dp.toPx())
                    drawLine(c, Offset(point.x + s, point.y + s * .58f), Offset(point.x, point.y + s * 1.16f), strokeWidth = 1.dp.toPx())
                    drawLine(c, Offset(point.x, point.y + s * 1.16f), Offset(point.x - s, point.y + s * .58f), strokeWidth = 1.dp.toPx())
                    drawLine(c, Offset(point.x - s, point.y + s * .58f), point, strokeWidth = 1.dp.toPx())
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(20.dp),
    tint: Color = Color.Unspecified,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val p = LocalPalette.current
    val material = SettingsStore.glassMaterial
    val interaction = interactionSource ?: remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) .965f else 1f,
        animationSpec = spring(dampingRatio = .62f, stiffness = Spring.StiffnessMedium),
        label = "kayx-crystal-press-scale"
    )
    val depth by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = tween(durationMillis = if (pressed) 90 else 360),
        label = "kayx-crystal-depth"
    )
    val water by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = tween(durationMillis = if (pressed) 420 else 520),
        label = "kayx-crystal-water"
    )

    val customTint = tint != Color.Unspecified && tint != p.fg
    val fill = remember(customTint, tint, material, p.dark, p.amoled, p.surface, p.groupFill) {
        when {
            customTint -> {
                val topAlpha = when (material) {
                    GlassMaterial.TRANSPARENT -> if (p.dark) .045f else .07f
                    GlassMaterial.DARK -> if (p.dark) .16f else .20f
                    GlassMaterial.LIGHT -> if (p.amoled) .07f else if (p.dark) .12f else .075f
                }
                Brush.verticalGradient(listOf(tint.copy(alpha = topAlpha), tint.copy(alpha = topAlpha * .28f)))
            }
            material == GlassMaterial.TRANSPARENT -> Brush.verticalGradient(
                listOf(p.surface.copy(alpha = if (p.dark) .09f else .18f), p.groupFill.copy(alpha = if (p.dark) .035f else .07f))
            )
            material == GlassMaterial.DARK -> Brush.verticalGradient(
                listOf(p.surface.copy(alpha = if (p.dark) .58f else .68f), p.groupFill.copy(alpha = if (p.dark) .34f else .42f))
            )
            // Shared translucent surface: let the page/background remain visible.
            p.amoled -> Brush.verticalGradient(
                listOf(Color.White.copy(alpha = .075f), Color.White.copy(alpha = .035f))
            )
            p.dark -> Brush.verticalGradient(
                listOf(p.surface.copy(alpha = .24f), p.groupFill.copy(alpha = .13f))
            )
            else -> Brush.verticalGradient(
                listOf(p.surface.copy(alpha = .48f), p.groupFill.copy(alpha = .24f))
            )
        }
    }
    val edge = remember(customTint, tint, material, p.dark, p.amoled, p.accent, p.separator) {
        when {
            customTint -> Brush.linearGradient(
                listOf(Color.White.copy(alpha = .48f), tint.copy(alpha = .24f), Color.White.copy(alpha = .18f))
            )
            material == GlassMaterial.TRANSPARENT -> Brush.linearGradient(
                listOf(Color.White.copy(alpha = .14f), p.separator.copy(alpha = .45f), p.accent.copy(alpha = .10f))
            )
            material == GlassMaterial.DARK -> Brush.linearGradient(
                listOf(Color.White.copy(alpha = .28f), p.accent.copy(alpha = .20f), p.separator)
            )
            p.amoled -> Brush.linearGradient(
                listOf(Color.White.copy(alpha = .22f), p.separator, p.accent.copy(alpha = .18f))
            )
            p.dark -> Brush.linearGradient(
                listOf(Color.White.copy(alpha = .20f), p.accent.copy(alpha = .18f), p.separator)
            )
            else -> Brush.linearGradient(
                listOf(Color.White, p.separator, p.accent.copy(alpha = .12f))
            )
        }
    }

    val base = modifier
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            rotationX = depth * 1.15f
            rotationY = -depth * .75f
            cameraDistance = 18f * density
        }
        .shadow(
            elevation = if (pressed) 2.dp else if (p.dark) 5.dp else 3.dp,
            shape = shape,
            clip = false,
            ambientColor = p.accent.copy(alpha = if (p.dark) .07f else .035f),
            spotColor = Color.Black.copy(alpha = if (p.dark) .22f else .075f)
        )
        .clip(shape)
        .background(fill, shape)
        .drawBehind {
            val topHighlight = if (p.dark) .30f else .88f
            val bevel = if (p.dark) .16f else .48f
            // Upper glass reflection and lower bevel make the surface read as a thick crystal.
            drawLine(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = topHighlight), Color.White.copy(alpha = .24f), Color.Transparent)
                ),
                start = Offset(size.width * .09f, 1.dp.toPx()),
                end = Offset(size.width * .91f, 1.dp.toPx()),
                strokeWidth = 1.35.dp.toPx()
            )
            drawLine(
                brush = Brush.horizontalGradient(
                    listOf(Color.Transparent, p.accent.copy(alpha = bevel), Color.White.copy(alpha = .10f), Color.Transparent)
                ),
                start = Offset(size.width * .16f, size.height - 1.dp.toPx()),
                end = Offset(size.width * .84f, size.height - 1.dp.toPx()),
                strokeWidth = 1.dp.toPx()
            )
            // Soft crystal bloom and touch-only water ring; static when idle.
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(p.accent.copy(alpha = if (p.dark) .12f else .055f), Color.Transparent),
                    center = Offset(size.width * .12f, size.height * .04f),
                    radius = maxOf(size.width, size.height) * .92f
                ),
                radius = maxOf(size.width, size.height) * .92f,
                center = Offset(size.width * .12f, size.height * .04f)
            )
            if (water > 0.015f) {
                val maxRadius = maxOf(size.width, size.height) * .78f
                drawCircle(
                    color = p.accent.copy(alpha = (1f - water) * .22f + if (pressed) .08f else 0f),
                    radius = maxRadius * (.20f + water * .76f),
                    center = Offset(size.width * .5f, size.height * .44f),
                    style = Stroke(width = (1.25f - water * .45f).dp.toPx())
                )
            }
            // Inner top bevel and lower refraction line.
            drawRoundRect(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = if (p.dark) .12f else .34f), Color.Transparent),
                    0f, size.height * .34f
                ),
                topLeft = Offset(size.width * .025f, size.height * .025f),
                size = androidx.compose.ui.geometry.Size(size.width * .95f, size.height * .94f),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(18.dp.toPx()),
                style = Stroke(width = .7.dp.toPx())
            )
            if (customTint) {
                drawLine(
                    color = tint.copy(alpha = .22f),
                    start = Offset(size.width * .18f, size.height - 1f),
                    end = Offset(size.width * .82f, size.height - 1f),
                    strokeWidth = 1.dp.toPx()
                )
            }
        }
        .border(1.dp, edge, shape)

    val clickable = if (onClick != null || onLongClick != null) {
        base.combinedClickable(
            interactionSource = interaction,
            indication = null,
            onClick = { onClick?.invoke() },
            onLongClick = onLongClick
        )
    } else base

    Box(clickable) {
        CompositionLocalProvider(LocalIcon3DPressed provides (pressed && (onClick != null || onLongClick != null))) {
            content()
        }
    }
}
