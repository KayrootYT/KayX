package com.kayx.manager.ui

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.kayx.manager.ui.experimental.KayXGlassShaderPrototype
import com.kayx.manager.ui.experimental.KayXSourceGlassMaterial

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
    artworkRes: Int? = null,
    backdrop: Bitmap? = null,
    useSourceMaterial: Boolean = false,
    onIconBounds: ((Rect) -> Unit)? = null
) {
    val context = LocalContext.current
    val glassPrefs = remember(context) { context.getSharedPreferences("kayx_settings", android.content.Context.MODE_PRIVATE) }
    val configuredIor = glassPrefs.getFloat("liquid_glass_ior", 1.15f)
    val configuredDispersion = glassPrefs.getFloat("liquid_glass_dispersion", 1.1f)
    val configuredRipple = glassPrefs.getFloat("liquid_glass_ripple", 1.2f)
    val configuredReduceMotion = glassPrefs.getBoolean("liquid_glass_reduce_motion", false)
    val configuredReduceTransparency = glassPrefs.getBoolean("liquid_glass_reduce_transparency", false)
    val configuredMaterial = glassPrefs.getString("liquid_glass_material", null)
    val configuredAppearance = when (configuredMaterial) {
        "DARK" -> 1f
        "CLEAR", "TRANSPARENT" -> 2f
        "LIGHT" -> 0f
        else -> if (amoled) 2f else if (dark) 1f else 0f
    }
    val density = LocalDensity.current
    val sizePx = with(density) { size.toPx() }
    val runtimeShader = remember(backdrop, sizePx, tint, configuredIor, configuredDispersion) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            backdrop != null && !backdrop.isRecycled
        ) runCatching {
            KayXGlassShaderPrototype.create(
                backdrop = backdrop!!,
                widthPx = sizePx,
                heightPx = sizePx,
                radiusPx = sizePx * 0.25f,
                symbolColor = tint,
                refractionPx = 3.2f,
                ior = configuredIor,
                dispersion = configuredDispersion
            )
        }.getOrNull() else null
    }
    val shaderPaint = remember(runtimeShader) {
        runtimeShader?.let { Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = it } }
    }
    val sourceRuntimeShader = remember(useSourceMaterial, backdrop, sizePx, tint, configuredIor, configuredDispersion) {
        if (useSourceMaterial && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            backdrop != null && !backdrop.isRecycled
        ) runCatching {
            KayXSourceGlassMaterial.create(
                backdrop = backdrop,
                widthPx = sizePx,
                heightPx = sizePx,
                radiusPx = sizePx * 0.25f,
                tint = tint,
                ior = configuredIor,
                dispersion = configuredDispersion
            )
        }.getOrNull() else null
    }
    val sourceShaderPaint = remember(sourceRuntimeShader) {
        sourceRuntimeShader?.let { Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = it } }
    }

    val pressProgress by animateFloatAsState(
        targetValue = if (pressed && !configuredReduceMotion) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
        label = "kayx-liquid-glass-press"
    )
    val rippleAge = remember { Animatable(2.4f) }
    val rippleScope = rememberCoroutineScope()
    LaunchedEffect(pressed, configuredReduceMotion) {
        if (pressed && !configuredReduceMotion) {
            rippleAge.snapTo(0f)
            rippleScope.launch { rippleAge.animateTo(2.4f, animationSpec = tween(920)) }
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .onGloballyPositioned { coordinates ->
                val b = coordinates.boundsInWindow()
                val next = Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
                if (next.width() > 0 && next.height() > 0) onIconBounds?.invoke(next)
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
            val radius = this.size.width * 0.25f
            var shaderDrawn = false
            if (useSourceMaterial && sourceShaderPaint != null && sourceRuntimeShader != null) {
                KayXSourceGlassMaterial.updateInteraction(
                    shader = sourceRuntimeShader,
                    press = pressProgress,
                    rippleAge = rippleAge.value,
                    rippleStrength = if (rippleAge.value < 2.4f && !configuredReduceMotion) configuredRipple else 0f,
                    appearance = configuredAppearance,
                    reduceTransparency = configuredReduceTransparency
                )
                drawIntoCanvas { canvas ->
                    if (canvas.nativeCanvas.isHardwareAccelerated) {
                        canvas.nativeCanvas.drawRoundRect(
                            0f, 0f, this.size.width, this.size.height,
                            radius, radius, sourceShaderPaint
                        )
                        shaderDrawn = true
                    }
                }
            }
            if (!shaderDrawn && shaderPaint != null && runtimeShader != null) {
                KayXGlassShaderPrototype.updateInteraction(
                    shader = runtimeShader,
                    press = pressProgress,
                    rippleAge = rippleAge.value,
                    rippleStrength = if (rippleAge.value < 2.4f && !configuredReduceMotion) configuredRipple else 0f,
                    rippleX = 0f,
                    rippleY = 0f,
                    appearance = configuredAppearance,
                    reduceTransparency = if (configuredReduceTransparency) 1f else 0f
                )
                drawIntoCanvas { canvas ->
                    if (canvas.nativeCanvas.isHardwareAccelerated) {
                        canvas.nativeCanvas.drawRoundRect(
                            0f, 0f, this.size.width, this.size.height,
                            radius, radius, shaderPaint
                        )
                        shaderDrawn = true
                    }
                }
            }
            if (!shaderDrawn) {
                // Graceful clear-glass fallback when PixelCopy, AGSL or a hardware Canvas is unavailable.
                drawRoundRect(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (configuredReduceTransparency) 0.42f else when (configuredMaterial) {
                                "CLEAR", "TRANSPARENT" -> 0.045f
                                "DARK" -> 0.075f
                                "LIGHT" -> 0.15f
                                else -> if (amoled) 0.055f else if (dark) 0.075f else 0.15f
                            }),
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
                start = androidx.compose.ui.geometry.Offset(this.size.width * 0.22f, this.size.height * 0.075f),
                end = androidx.compose.ui.geometry.Offset(this.size.width * 0.55f, this.size.height * 0.055f),
                strokeWidth = 0.8.dp.toPx()
            )
            drawRoundRect(
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.12f), Color.Transparent)
                ),
                topLeft = androidx.compose.ui.geometry.Offset(this.size.width * 0.12f, this.size.height * 0.08f),
                size = androidx.compose.ui.geometry.Size(this.size.width * 0.76f, this.size.height * 0.24f),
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

