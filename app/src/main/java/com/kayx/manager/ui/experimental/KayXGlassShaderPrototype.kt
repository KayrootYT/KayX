package com.kayx.manager.ui.experimental

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.os.Build
import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/**
 * Native AGSL port of the uploaded Liquid Glass Button WebGL material.
 * The caller supplies a sanitized snapshot of the scene behind the icon.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object KayXGlassShaderPrototype {
    private const val BACKDROP = "backdrop"
    private const val SOURCE = """
        uniform shader backdrop;
        uniform float2 size;
        uniform float radius;
        uniform float refractPx;
        uniform float ior;
        uniform float dispersion;
        uniform float rippleAge;
        uniform float rippleStrength;
        uniform float2 rippleCenter;
        uniform float press;
        uniform float active;
        uniform float appearance;
        uniform float reduceTransparency;
        layout(color) uniform vec4 symbolColor;

        float roundedBoxSdf(float2 p, float2 halfSize, float r) {
            float2 q = abs(p) - halfSize + float2(r);
            return length(max(q, float2(0.0))) +
                   min(max(q.x, q.y), 0.0) - r;
        }

        half4 main(float2 coord) {
            float2 center = size * 0.5;
            float2 p = coord - center;
            float d = roundedBoxSdf(p, center - float2(1.0), radius);
            float2 ex = float2(1.0, 0.0);
            float2 ey = float2(0.0, 1.0);
            float2 grad = float2(
                roundedBoxSdf(p + ex, center - float2(1.0), radius) -
                roundedBoxSdf(p - ex, center - float2(1.0), radius),
                roundedBoxSdf(p + ey, center - float2(1.0), radius) -
                roundedBoxSdf(p - ey, center - float2(1.0), radius)
            );
            float2 normal = grad / max(length(grad), 0.0001);

            // Refraction and restrained chromatic dispersion are strongest at the rim.
            float bevel = min(size.x, size.y) * 0.52;
            float edge = clamp(1.0 + d / bevel, 0.0, 1.0);
            float lens = pow(edge, 2.15);
            float amount = lens * refractPx * (ior - 0.6) * 1.7;
            float split = dispersion * 0.035;

            // Expanding touch ripple, animated only while a press is active.
            float2 rp = p - rippleCenter;
            float distanceFromTouch = length(rp);
            float front = rippleAge * 190.0;
            float envelope = exp(-abs(distanceFromTouch - front) / 19.0) *
                             exp(-rippleAge * 1.7) * rippleStrength;
            float2 rippleOffset = normalize(rp + float2(0.0001)) *
                                  sin((distanceFromTouch - front) * 0.16) *
                                  envelope * 6.0;

            float2 refracted = normal * amount;
            half4 base = backdrop.eval(clamp(coord, float2(0.0), size));
            half3 refractedColor;
            refractedColor.r = backdrop.eval(clamp(coord + refracted * (1.0 - split) + rippleOffset, float2(0.0), size)).r;
            refractedColor.g = backdrop.eval(clamp(coord + refracted + rippleOffset, float2(0.0), size)).g;
            refractedColor.b = backdrop.eval(clamp(coord + refracted * (1.0 + split) + rippleOffset, float2(0.0), size)).b;

            // Clear transmission with a very light frost; no opaque colour tile.
            float frost = reduceTransparency > 0.5 ? 0.34 : (appearance > 1.5 ? 0.018 : (appearance > 0.5 ? 0.028 : 0.042));
            half3 color = mix(refractedColor, half3(0.91, 0.95, 1.0), half(frost));

            float rim = exp(-abs(d + 1.0) * 0.40);
            float innerReflection = exp(-abs(d + 7.0) * 0.17);
            float2 keyLight = normalize(float2(-0.62, -0.78));
            float specular = pow(max(dot(normal, keyLight), 0.0), 11.0) * edge;
            float counterLight = pow(max(dot(normal, normalize(float2(0.65, 0.72))), 0.0), 8.0) * edge;

            color += half3(1.0) * half(specular * 0.32 + rim * 0.055);
            color += half3(0.72, 0.84, 1.0) * half(counterLight * 0.12);
            color += half3(symbolColor.rgb) * half(innerReflection * 0.025);
            color += half3(0.78, 0.88, 1.0) * half(active * 0.055);

            // Soft contact and touch highlights, not a neon glow.
            float touchGlow = exp(-distanceFromTouch / (min(size.x, size.y) * 0.55));
            color += half3(1.0, 0.94, 0.82) * half(touchGlow * press * 0.10);
            float inner = 1.0 - smoothstep(-0.8, 0.8, d);
            color *= half(1.0 - 0.035 * (1.0 - edge));
            return half4(mix(base.rgb, color, half(inner)), base.a);
        }
    """

    fun create(
        backdrop: Bitmap,
        widthPx: Float,
        heightPx: Float,
        radiusPx: Float,
        symbolColor: Color,
        refractionPx: Float = 3.2f,
        ior: Float = 1.15f,
        dispersion: Float = 0.85f
    ): RuntimeShader {
        require(!backdrop.isRecycled) { "Backdrop bitmap has been recycled" }
        require(widthPx > 0f && heightPx > 0f) { "Shader dimensions must be positive" }

        return RuntimeShader(SOURCE).apply {
            val bitmapShader = BitmapShader(backdrop, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            bitmapShader.setLocalMatrix(Matrix().apply {
                setScale(widthPx / backdrop.width, heightPx / backdrop.height)
            })
            setInputShader(BACKDROP, bitmapShader)
            setFloatUniform("size", widthPx, heightPx)
            setFloatUniform("radius", radiusPx.coerceIn(0f, minOf(widthPx, heightPx) / 2f))
            setFloatUniform("refractPx", refractionPx.coerceIn(0f, 8f))
            setFloatUniform("ior", ior.coerceIn(0.3f, 1.9f))
            setFloatUniform("dispersion", dispersion.coerceIn(0f, 2.5f))
            setFloatUniform("rippleAge", 0f)
            setFloatUniform("rippleStrength", 0f)
            setFloatUniform("rippleCenter", widthPx * 0.5f, heightPx * 0.5f)
            setFloatUniform("press", 0f)
            setFloatUniform("active", 0f)
            setFloatUniform("appearance", 0f)
            setFloatUniform("reduceTransparency", 0f)
            setColorUniform("symbolColor", symbolColor.toArgb())
        }
    }

    fun updateInteraction(
        shader: RuntimeShader,
        press: Float,
        rippleAge: Float,
        rippleStrength: Float,
        rippleX: Float,
        rippleY: Float,
        appearance: Float,
        reduceTransparency: Float = 0f,
        active: Float = 0f
    ) {
        shader.setFloatUniform("press", press.coerceIn(0f, 1f))
        shader.setFloatUniform("active", active.coerceIn(0f, 1f))
        shader.setFloatUniform("rippleAge", rippleAge.coerceIn(0f, 2.4f))
        shader.setFloatUniform("rippleStrength", rippleStrength.coerceIn(0f, 2.2f))
        shader.setFloatUniform("rippleCenter", rippleX, rippleY)
        shader.setFloatUniform("appearance", appearance.coerceIn(0f, 2f))
        shader.setFloatUniform("reduceTransparency", reduceTransparency.coerceIn(0f, 1f))
    }
}
