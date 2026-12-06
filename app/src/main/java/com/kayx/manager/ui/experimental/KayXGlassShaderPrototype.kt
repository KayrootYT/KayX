package com.kayx.manager.ui.experimental

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import android.graphics.RuntimeShader

/**
 * Phase 3 experimental AGSL glass renderer.
 *
 * This is deliberately isolated from HomeScreen. The caller must provide a bitmap
 * snapshot of the backdrop in the same pixel coordinate space as the target icon.
 * It samples and slightly displaces that backdrop inside a rounded glass body,
 * then adds restrained edge Fresnel and specular responses.
 *
 * API 26-32 must continue using the existing Compose fallback. Do not call this
 * class below API 33.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object KayXGlassShaderPrototype {
    private const val BACKDROP = "backdrop"
    private const val SOURCE = """
        uniform shader backdrop;
        uniform float2 size;
        uniform float radius;
        uniform float refractPx;
        layout(color) uniform vec4 symbolColor;

        float roundedBoxSdf(float2 p, float2 halfSize, float r) {
            float2 q = abs(p) - halfSize + float2(r);
            return length(max(q, float2(0.0))) +
                   min(max(q.x, q.y), 0.0) - r;
        }

        half4 main(float2 coord) {
            float2 center = size * 0.5;
            float2 p = coord - center;
            float d = roundedBoxSdf(p, center - float2(1.5), radius);

            // Approximate surface normal from the signed-distance gradient.
            float2 grad = float2(
                roundedBoxSdf(p + float2(1.0, 0.0), center - float2(1.5), radius) -
                roundedBoxSdf(p - float2(1.0, 0.0), center - float2(1.5), radius),
                roundedBoxSdf(p + float2(0.0, 1.0), center - float2(1.5), radius) -
                roundedBoxSdf(p - float2(0.0, 1.0), center - float2(1.5), radius)
            );
            float2 normal = grad / max(length(grad), 0.0001);

            // Refractive displacement peaks at the perimeter and fades inward.
            float edge = exp(-max(-d, 0.0) * 0.18) *
                         (1.0 - smoothstep(0.0, 2.0, d));
            float2 displaced = coord + normal * refractPx * edge;
            half4 scene = backdrop.eval(displaced);

            // Clear-glass transmission: preserve the scene rather than painting a fill.
            float rim = exp(-abs(d + 1.0) * 0.42);
            float innerReflection = exp(-abs(d + 7.0) * 0.18);
            float2 lightDir = normalize(float2(-0.62, -0.78));
            float specular = pow(max(dot(normal, lightDir), 0.0), 10.0) * edge;

            half3 glass = scene.rgb;
            glass += half3(0.10, 0.13, 0.16) * half(rim * 0.16);
            glass += half3(symbolColor.rgb) * half(innerReflection * 0.035);
            glass += half3(1.0) * half(specular * 0.20);

            float inside = 1.0 - smoothstep(-0.8, 0.8, d);
            return half4(mix(scene.rgb, glass, half(inside)), scene.a);
        }
    """

    /**
     * Creates a shader for a glass icon. [backdrop] must already be cropped to
     * the icon's backdrop region; it is scaled to the requested shader dimensions.
     * No screen capture is performed here.
     */
    fun create(
        backdrop: Bitmap,
        widthPx: Float,
        heightPx: Float,
        radiusPx: Float,
        symbolColor: Color,
        refractionPx: Float = 3.0f
    ): RuntimeShader {
        require(!backdrop.isRecycled) { "Backdrop bitmap has been recycled" }
        require(widthPx > 0f && heightPx > 0f) { "Shader dimensions must be positive" }

        return RuntimeShader(SOURCE).apply {
            val bitmapShader = BitmapShader(backdrop, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            bitmapShader.setLocalMatrix(
                Matrix().apply {
                    setScale(widthPx / backdrop.width, heightPx / backdrop.height)
                }
            )
            setInputShader(BACKDROP, bitmapShader)
            setFloatUniform("size", widthPx, heightPx)
            setFloatUniform("radius", radiusPx.coerceIn(0f, minOf(widthPx, heightPx) / 2f))
            setFloatUniform("refractPx", refractionPx.coerceIn(0f, 8f))
            setColorUniform("symbolColor", symbolColor.toArgb())
        }
    }
}
