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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.kayx.manager.data.settings.BgStyle
import com.kayx.manager.data.settings.SettingsStore
import com.kayx.manager.ui.theme.LocalPalette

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
    content: @Composable BoxScope.() -> Unit
) {
    val p = LocalPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) .982f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "kayx-surface-press"
    )

    val customTint = tint != Color.Unspecified && tint != p.fg
    val fill = remember(customTint, tint, p.dark, p.amoled, p.surface, p.groupFill) {
        when {
            customTint -> Brush.verticalGradient(
                listOf(tint.copy(alpha = if (p.dark) .20f else .12f), tint.copy(alpha = .055f))
            )
            p.amoled -> SolidColor(p.groupFill)
            p.dark -> Brush.verticalGradient(
                listOf(p.surface.copy(alpha = .97f), p.groupFill.copy(alpha = .99f))
            )
            else -> Brush.verticalGradient(
                listOf(p.surface.copy(alpha = .99f), p.groupFill.copy(alpha = .97f))
            )
        }
    }
    val edge = remember(customTint, tint, p.dark, p.amoled, p.accent, p.separator) {
        when {
            customTint -> Brush.linearGradient(
                listOf(tint.copy(alpha = .62f), p.separator, tint.copy(alpha = .28f))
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
        .graphicsLayer { scaleX = scale; scaleY = scale }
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
            drawLine(
                color = Color.White.copy(alpha = if (p.dark) .20f else .72f),
                start = Offset(size.width * .08f, 1f),
                end = Offset(size.width * .92f, 1f),
                strokeWidth = 1.dp.toPx()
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

    Box(clickable, content = content)
}
