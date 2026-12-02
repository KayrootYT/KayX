package com.kayx.manager.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.kayx.manager.data.settings.SettingsStore
import com.kayx.manager.ui.theme.LocalPalette

/**
 * KayX Liquid Glass surface system.
 *
 * The backdrop is intentionally static: no continuously-running canvas animation or blur.
 * This keeps scrolling file lists and low-memory devices responsive while retaining depth,
 * soft light falloff and a restrained glass edge.
 */
@Composable
fun Modifier.glassBackground(): Modifier {
    val p = LocalPalette.current
    return background(p.bg).drawBehind {
        if (p.amoled) return@drawBehind
        val glowAlpha = if (p.dark) .10f else .075f
        drawRect(
            Brush.radialGradient(
                colors = listOf(p.accent.copy(alpha = glowAlpha), Color.Transparent),
                center = Offset(size.width * .08f, size.height * .04f),
                radius = size.width * .95f
            )
        )
        drawRect(
            Brush.radialGradient(
                colors = listOf(p.accent2.copy(alpha = glowAlpha * .65f), Color.Transparent),
                center = Offset(size.width * .96f, size.height * .72f),
                radius = size.width * .82f
            )
        )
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
        targetValue = if (pressed) .988f else 1f,
        animationSpec = tween(130),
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
                listOf(Color(0xFF202630).copy(alpha = .94f), Color(0xFF151A22).copy(alpha = .96f))
            )
            else -> Brush.verticalGradient(
                listOf(Color.White.copy(alpha = .98f), Color(0xFFF9FAFC).copy(alpha = .96f))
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
        .graphicsScale(scale)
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
            // A fine top reflection is enough to read as glass; avoid noisy rainbow borders.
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

private fun Modifier.graphicsScale(scale: Float): Modifier =
    this.then(Modifier.graphicsLayerScale(scale))

private fun Modifier.graphicsLayerScale(scale: Float): Modifier =
    androidx.compose.ui.graphics.graphicsLayer(
        scaleX = scale,
        scaleY = scale
    )
