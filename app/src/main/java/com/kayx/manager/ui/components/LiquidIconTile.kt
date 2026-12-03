package com.kayx.manager.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.intellij.lang.annotations.Language

@Language("AGSL")
private const val LIQUID_GLASS_SHADER = """
    uniform float2 iResolution;
    uniform float iTime;
    uniform float iPressProgress;
    uniform half4 iTintColor;

    float sdRoundBox(float2 p, float2 b, float r) {
        float2 q = abs(p) - b + r;
        return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
    }

    half4 main(float2 fragCoord) {
        float2 p = (fragCoord - 0.5 * iResolution) / min(iResolution.x, iResolution.y);
        float d = sdRoundBox(p, float2(0.46), 0.13);
        if (d > 0.0) return half4(0.0);

        float edgeFactor = smoothstep(-0.18, 0.0, d);
        float wave = sin(p.x * 14.0 + iTime * 1.8) * cos(p.y * 14.0 - iTime * 1.4) * 0.012;
        float ripple = sin(length(p) * 26.0 - iPressProgress * 12.0)
            * exp(-length(p) * 3.5) * iPressProgress * 0.04;
        float n = wave + ripple;
        float2 lightDir = normalize(float2(-0.7, -0.7));
        float2 normal = normalize(p + float2(n * 4.0));
        float specular = pow(max(dot(normal, lightDir), 0.0), 6.0) * edgeFactor;
        float caustic = pow(max(dot(normal, -lightDir), 0.0), 4.0) * edgeFactor * 0.45;
        half3 baseGlass = mix(half3(0.08, 0.10, 0.14), iTintColor.rgb, 0.24 + edgeFactor * 0.22);
        baseGlass += half3(0.18, 0.28, 0.38) * (n * 6.0 + 0.08);
        half3 rimHighlight = half3(0.88, 0.96, 1.0) * specular * 0.95;
        half3 innerGlow = mix(half3(0.4, 0.8, 1.0), iTintColor.rgb, 0.5) * caustic;
        half3 finalColor = baseGlass + rimHighlight + innerGlow;
        float alpha = clamp(0.42 + edgeFactor * 0.48 + specular * 0.35, 0.0, 0.95);
        return half4(finalColor * alpha, alpha);
    }
"""

/**
 * GPU liquid-glass tile. On Android 13+ it uses an AGSL refraction shader;
 * older versions use a layered Compose bevel. Pass assetRes to render a
 * dedicated KayX VectorDrawable glyph instead of a generic Material icon.
 *
 * Wave animation is opt-in to avoid running one infinite animation per tile
 * across large scrolling grids.
 */
@Composable
fun LiquidIconTile(
    icon: ImageVector,
    contentDescription: String?,
    tintColor: Color = Color(0xFF38BDF8),
    tileSize: Dp = 46.dp,
    iconSize: Dp = 22.dp,
    cornerRadius: Dp = 14.dp,
    enableWaveAnimation: Boolean = false,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    assetRes: Int? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressProgress by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 350f),
        label = "liquid_press"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "liquid_wave")
    val time by if (enableWaveAnimation) {
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 6.28318f,
            animationSpec = infiniteRepeatable(
                animation = tween(5000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "wave_time"
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    val shape = RoundedCornerShape(cornerRadius)
    val clickableModifier = if (onClick != null) {
        Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick
        )
    } else Modifier

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(tileSize).clip(shape).then(clickableModifier)
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Some vendor GPU drivers reject AGSL at runtime. Keep Home usable.
            val shader = remember { runCatching { RuntimeShader(LIQUID_GLASS_SHADER) }.getOrNull() }
            val shaderBrush = remember(shader) {
                shader?.let { runCatching { ShaderBrush(it) }.getOrNull() }
            }
            Canvas(Modifier.matchParentSize()) {
                val cr = CornerRadius(cornerRadius.toPx())
                val shaderRendered = if (shader != null && shaderBrush != null) {
                    runCatching {
                        shader.setFloatUniform("iResolution", size.width, size.height)
                        shader.setFloatUniform("iTime", time)
                        shader.setFloatUniform("iPressProgress", pressProgress)
                        shader.setColorUniform(
                            "iTintColor",
                            android.graphics.Color.valueOf(tintColor.red, tintColor.green, tintColor.blue, tintColor.alpha)
                        )
                        drawRect(shaderBrush)
                    }.isSuccess
                } else {
                    false
                }

                // Driver failures can occur during uniform updates or drawing, not only construction.
                // Draw the deterministic Compose fallback in the same frame if any shader step fails.
                if (!shaderRendered) {
                    drawRoundRect(
                        Brush.verticalGradient(listOf(tintColor.copy(.28f), Color(0xFF0F172A).copy(.72f), tintColor.copy(.18f))),
                        cornerRadius = cr
                    )
                    drawRoundRect(
                        Brush.linearGradient(listOf(Color.White.copy(.48f), Color.Transparent)),
                        cornerRadius = cr
                    )
                }

                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(Color.White.copy(.65f), tintColor.copy(.35f), Color.White.copy(.25f))
                    ),
                    cornerRadius = cr,
                    style = Stroke(1.2.dp.toPx())
                )
            }
        } else {
            Canvas(Modifier.matchParentSize()) {
                val cr = CornerRadius(cornerRadius.toPx())
                drawRoundRect(
                    Brush.verticalGradient(
                        listOf(tintColor.copy(.28f), Color(0xFF0F172A).copy(.72f), tintColor.copy(.18f))
                    ), cornerRadius = cr
                )
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(.45f), Color.Transparent),
                        Offset.Zero, Offset(size.width * .6f, size.height * .6f)
                    ), cornerRadius = cr
                )
                drawCircle(
                    Color.White.copy(.55f), size.minDimension * .045f,
                    Offset(size.width * .22f, size.height * .20f)
                )
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(.60f), tintColor.copy(.30f), Color.White.copy(.20f))
                    ), cornerRadius = cr, style = Stroke(1.2.dp.toPx())
                )
            }
        }

        if (assetRes != null) {
            val glyphModifier = Modifier.size(iconSize).graphicsLayer {
                val scale = 1f - pressProgress * .08f
                scaleX = scale
                scaleY = scale
            }
            Image(painterResource(assetRes), contentDescription, modifier = glyphModifier)
        } else {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color(0xFFF1F5F9),
                modifier = Modifier.size(iconSize).offset(y = 1.5.dp).graphicsLayer {
                    val scale = 1f - pressProgress * .08f
                    scaleX = scale
                    scaleY = scale
                }
            )
        }
    }
}
