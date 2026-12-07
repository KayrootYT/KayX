package com.kayx.manager.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kayx.manager.ui.experimental.KayXGlassShaderPrototype
import com.kayx.manager.ui.experimental.KayXWindowBackdropCapture
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Native Liquid Glass icon based on the supplied WebGL button:
 * - captured scene transmission and AGSL refraction
 * - subtle IOR/dispersion and touch ripple
 * - raised, original-colour foreground glyph
 * - restrained optical highlights, no opaque/double bezel
 *
 * PixelCopy is one-shot and debounced after layout/scroll settles. API 26-32
 * use the Compose material fallback; API 33+ uses the AGSL refraction shader.
 */
@Composable
fun KayXLiquidGlassIcon(
    kind: String,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 54.dp,
    dark: Boolean = false,
    amoled: Boolean = false,
    pressed: Boolean = false,
    glyph: ImageVector? = null,
    artworkRes: Int? = null
) {
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val sizePx = with(density) { size.toPx() }
    val window = remember(context) { context.findActivityForGlassIcon()?.window }

    var pendingBounds by remember { mutableStateOf<Rect?>(null) }
    var capturedBounds by remember { mutableStateOf<Rect?>(null) }
    var backdrop by remember { mutableStateOf<Bitmap?>(null) }

    // Wait until scrolling/layout settles, then capture only this visible icon.
    // The helper removes the icon itself from the sample to prevent feedback.
    LaunchedEffect(pendingBounds, window, view) {
        val iconRect = pendingBounds ?: return@LaunchedEffect
        val targetWindow = window ?: return@LaunchedEffect
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !view.isAttachedToWindow) return@LaunchedEffect
        if (capturedBounds == iconRect) return@LaunchedEffect
        delay(180)
        val decor = targetWindow.decorView
        val windowBounds = Rect(0, 0, decor.width, decor.height)
        val margin = (sizePx * 0.22f).roundToInt().coerceAtLeast(2)
        val source = Rect(
            iconRect.left - margin,
            iconRect.top - margin,
            iconRect.right + margin,
            iconRect.bottom + margin
        )
        if (!windowBounds.contains(iconRect) || !windowBounds.contains(source)) return@LaunchedEffect
        val excluded = Rect(
            iconRect.left - source.left,
            iconRect.top - source.top,
            iconRect.right - source.left,
            iconRect.bottom - source.top
        )
        capturedBounds = iconRect
        KayXWindowBackdropCapture.captureExcluding(targetWindow, source, excluded) { bitmap ->
            if (bitmap != null && !bitmap.isRecycled) {
                backdrop = bitmap
            }
        }
    }

    // The current frame owns its captured bitmap; recycle it when replaced/disposed.
    DisposableEffect(backdrop) {
        val owned = backdrop
        onDispose {
            if (owned != null && !owned.isRecycled) owned.recycle()
        }
    }

    val runtimeShader = remember(backdrop, sizePx, tint) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            backdrop != null && !backdrop.isRecycled
        ) runCatching {
            KayXGlassShaderPrototype.create(
                backdrop = backdrop!!,
                widthPx = sizePx,
                heightPx = sizePx,
                radiusPx = sizePx * 0.25f,
                symbolColor = tint,
                refractionPx = 3.2f
            )
        }.getOrNull() else null
    }
    val shaderPaint = remember(runtimeShader) {
        runtimeShader?.let { Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = it } }
    }

    val pressProgress by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
        label = "kayx-liquid-glass-press"
    )
    val rippleAge = remember { Animatable(2.4f) }
    LaunchedEffect(pressed) {
        if (pressed) {
            rippleAge.snapTo(0f)
            scope.launch { rippleAge.animateTo(2.4f, animationSpec = tween(920)) }
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .onGloballyPositioned { coordinates ->
                val b = coordinates.boundsInWindow()
                val next = Rect(
                    b.left.roundToInt(), b.top.roundToInt(),
                    b.right.roundToInt(), b.bottom.roundToInt()
                )
                if (next.width() > 0 && next.height() > 0 && pendingBounds != next) {
                    pendingBounds = next
                }
            }
            .graphicsLayer {
                val tilt = pressProgress * 1.8f
                rotationX = -tilt
                rotationY = tilt
                scaleX = 1f + pressProgress * 0.025f
                scaleY = 1f + pressProgress * 0.025f
                cameraDistance = 18f * density.density
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(size)) {
            val radius = size.width * 0.25f
            if (shaderPaint != null && runtimeShader != null) {
                KayXGlassShaderPrototype.updateInteraction(
                    shader = runtimeShader,
                    press = pressProgress,
                    rippleAge = rippleAge.value,
                    rippleStrength = if (rippleAge.value < 2.4f) 1f else 0f,
                    rippleX = this.size.width * 0.5f,
                    rippleY = this.size.height * 0.5f,
                    appearance = if (amoled) 2f else if (dark) 1f else 0f
                )
                drawIntoCanvas { canvas ->
                    if (canvas.nativeCanvas.isHardwareAccelerated) {
                        canvas.nativeCanvas.drawRoundRect(
                            0f, 0f, this.size.width, this.size.height,
                            radius, radius, shaderPaint
                        )
                    }
                }
            } else {
                // Graceful clear-glass fallback when PixelCopy/AGSL is unavailable.
                drawRoundRect(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (amoled) 0.055f else if (dark) 0.075f else 0.15f),
                            Color.White.copy(alpha = if (amoled) 0.012f else 0.035f),
                            tint.copy(alpha = if (amoled) 0.035f else 0.055f)
                        )
                    ),
                    cornerRadius = CornerRadius(radius)
                )
            }

            // Single optical rim and a broad top-left reflection.
            drawRoundRect(
                Color.White.copy(alpha = if (dark || amoled) 0.24f else 0.38f),
                cornerRadius = CornerRadius(radius),
                style = Stroke(width = 0.85.dp.toPx())
            )
            drawLine(
                Color.White.copy(alpha = 0.52f),
                start = androidx.compose.ui.geometry.Offset(size.width * 0.22f, size.height * 0.075f),
                end = androidx.compose.ui.geometry.Offset(size.width * 0.55f, size.height * 0.055f),
                strokeWidth = 0.8.dp.toPx()
            )
            drawRoundRect(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.12f), Color.Transparent)
                ),
                topLeft = androidx.compose.ui.geometry.Offset(size.width * 0.12f, size.height * 0.08f),
                size = androidx.compose.ui.geometry.Size(size.width * 0.76f, size.height * 0.24f),
                cornerRadius = CornerRadius(radius * 0.55f)
            )
        }

        if (glyph != null) {
            // A tiny offset underprint creates restrained thickness without a cartoon bevel.
            Icon(
                imageVector = glyph,
                contentDescription = kind,
                tint = Color.Black.copy(alpha = if (dark || amoled) 0.28f else 0.18f),
                modifier = Modifier.size(size * 0.52f).graphicsLayer { translationY = 1.35.dp.toPx() }
            )
            Icon(
                imageVector = glyph,
                contentDescription = kind,
                tint = tint,
                modifier = Modifier
                    .size(size * 0.52f)
                    .shadow(2.2.dp, androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
            )
        } else if (artworkRes != null) {
            Image(
                painter = painterResource(artworkRes),
                contentDescription = kind,
                modifier = Modifier.size(size * 0.78f),
                contentScale = ContentScale.Fit
            )
        }
    }
}

private tailrec fun Context.findActivityForGlassIcon(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityForGlassIcon()
    else -> null
}
