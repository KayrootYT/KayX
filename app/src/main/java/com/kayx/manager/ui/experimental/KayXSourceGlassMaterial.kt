package com.kayx.manager.ui.experimental

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color

/**
 * KayX integration of the supplied Liquid Glass AGSL material.
 *
 * The caller supplies a one-shot, icon-sized backdrop crop captured by
 * KayXWindowBackdropCapture. This keeps the shader independent from the
 * Home screen and avoids a per-frame PixelCopy.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal object KayXSourceGlassMaterial {
    private const val SOURCE = """
uniform shader uBg;
uniform float2 uSize;
uniform float4 uRect;
uniform float uR;
uniform float4 uRip;
uniform float uIor;
uniform float uDisp;
uniform float uRipS;
uniform float3 uTint;
uniform float uTintAmt;
uniform float uBlurMix;
uniform float uPress;
uniform float2 uTouch;
uniform float uShadow;

float sdf(float2 p, float2 b, float r) {
    float2 q = abs(p) - (b - float2(r));
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

float3 bgAt(float2 px) {
    return float3(uBg.eval(clamp(px, float2(0.5), uSize - float2(0.5))).rgb);
}

half4 main(float2 fc) {
    float2 px = fc;
    float2 p = px - uRect.xy;
    float2 hb = uRect.zw;
    float S = min(hb.x, hb.y);
    float r = min(uR, S);
    float d = sdf(p, hb, r);

    float sh = sdf(p - float2(0.0, hb.y * 0.08), hb, r);
    float shadow = exp(-max(sh, 0.0) / (hb.y * 0.18)) * step(0.0, d) * uShadow;
    float mask = 1.0 - smoothstep(-1.2, 1.2, d);
    if (mask <= 0.001) {
        return half4(0.0, 0.0, 0.0, shadow);
    }

    float2 ex = float2(1.5, 0.0);
    float2 ey = float2(0.0, 1.5);
    float2 n = normalize(float2(
        sdf(p + ex, hb, r) - sdf(p - ex, hb, r),
        sdf(p + ey, hb, r) - sdf(p - ey, hb, r)) + float2(0.00001));

    float2 rd = float2(0.0);
    if (uRip.y > 0.001) {
        float2 rp = p - uRip.zw;
        float rl = length(rp);
        float front = uRip.x * S * 3.47;
        float env = exp(-abs(rl - front) / (S * 0.35)) * exp(-uRip.x * 1.6) * uRip.y;
        rd = normalize(rp + float2(0.0001)) * sin((rl - front) * 12.0 / S) * env * uRipS * S * 0.12;
    }

    float dd = -d;
    float bw = S * 0.24;
    float tt = clamp(dd / bw, 0.0, 1.0);
    float kk = uDisp * 0.09;
    float2 off = n * pow(1.0 - tt, 2.0) * S * 0.42 * (uIor - 0.6 + uPress * 0.35);

    float3 rf = float3(
        bgAt(px + off * (1.0 - kk) + rd).r,
        bgAt(px + off + rd).g,
        bgAt(px + off * (1.0 + kk) + rd).b);

    float3 bl = bgAt(px + rd);
    for (int i = 0; i < 8; i++) {
        float a = float(i) * 0.7854;
        bl += bgAt(px + float2(cos(a), sin(a)) * S * 0.30)
            + bgAt(px + float2(cos(a + 0.39), sin(a + 0.39)) * S * 0.19)
            + bgAt(px + float2(cos(a + 0.2), sin(a + 0.2)) * S * 0.09);
    }
    bl /= 25.0;

    float3 c = mix(rf, bl, smoothstep(0.0, 0.5, tt) * uBlurMix);
    c = mix(c, uTint, uTintAmt + uPress * 0.04);

    float l1 = pow(max(dot(n, normalize(float2(-0.6, -0.8))), 0.0), 2.0);
    float l2 = pow(max(dot(n, normalize(float2(0.6, 0.8))), 0.0), 2.0);
    float w = S * 0.018;
    float q = (dd - w) / w;
    c += exp(-q * q) * (0.10 + l1 * 0.55 + l2 * 0.22);
    c += exp(-dd / (S * 0.06)) * (l1 * 0.06 + l2 * 0.04);

    float3 iconCol = mix(float3(0.72, 0.86, 1.0), float3(1.0, 0.78, 0.32), smoothstep(-0.6, 0.6, n.x - n.y));
    float3 bgEdge = clamp(float3(
        bgAt(px + n * S * 0.10 + rd).r,
        bgAt(px + n * S * 0.08 + rd).g,
        bgAt(px + n * S * 0.06 + rd).b) * 1.35 + float3(0.06), float3(0.0), float3(1.0));
    float3 borderCol = mix(iconCol, bgEdge, 0.5);
    c += borderCol * exp(-dd / (S * 0.055)) * 0.6;

    c += exp(-length(p - uTouch) / (S * 0.55)) * uPress * 0.14;
    c += length(rd) * 0.008;

    float3 warm = float3(1.0, 0.8, 0.45);
    float3 cool = float3(0.72, 0.86, 1.0);
    float gsun = exp(-length(p - float2(hb.x * 0.28, -hb.y * 0.2)) / (S * 0.85));
    float gcl = exp(-length(p - float2(-hb.x * 0.12, hb.y * 0.2)) / (S * 0.85));
    c += (warm * gsun + cool * gcl) * uPress * 0.35;
    float cr = smoothstep(0.55, 1.0, abs(p.x) / hb.x * 0.5 + abs(p.y) / hb.y * 0.5);
    float3 ec = mix(cool, warm, smoothstep(-0.7, 0.7, n.x - n.y));
    c += ec * exp(d / (S * 0.16)) * (0.5 + cr) * uPress * 0.55;

    c = clamp(c, float3(0.0), float3(1.0));
    return half4(half3(c * mask), half(mask));
}
"""

    fun create(
        backdrop: Bitmap,
        widthPx: Float,
        heightPx: Float,
        radiusPx: Float,
        tint: Color,
        ior: Float,
        dispersion: Float
    ): RuntimeShader {
        require(!backdrop.isRecycled) { "Backdrop bitmap has been recycled" }
        require(widthPx > 0f && heightPx > 0f) { "Shader dimensions must be positive" }

        val shader = RuntimeShader(SOURCE)
        val backdropShader = BitmapShader(backdrop, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        backdropShader.setLocalMatrix(Matrix().apply {
            setScale(widthPx / backdrop.width, heightPx / backdrop.height)
        })
        shader.setInputShader("uBg", backdropShader)
        shader.setFloatUniform("uSize", widthPx, heightPx)
        shader.setFloatUniform("uRect", widthPx * 0.5f, heightPx * 0.5f, widthPx * 0.47f, heightPx * 0.47f)
        shader.setFloatUniform("uR", radiusPx.coerceIn(0f, minOf(widthPx, heightPx) * 0.5f))
        shader.setFloatUniform("uRip", 2.4f, 0f, 0f, 0f)
        shader.setFloatUniform("uIor", ior.coerceIn(0.6f, 1.9f))
        shader.setFloatUniform("uDisp", dispersion.coerceIn(0f, 2.5f))
        shader.setFloatUniform("uRipS", 1f)
        shader.setFloatUniform("uTint", tint.red, tint.green, tint.blue)
        shader.setFloatUniform("uTintAmt", 0.045f)
        shader.setFloatUniform("uBlurMix", 0.18f)
        shader.setFloatUniform("uPress", 0f)
        shader.setFloatUniform("uTouch", 0f, 0f)
        shader.setFloatUniform("uShadow", 0.32f)
        return shader
    }

    fun updateInteraction(
        shader: RuntimeShader,
        press: Float,
        rippleAge: Float,
        rippleStrength: Float,
        appearance: Float,
        reduceTransparency: Boolean
    ) {
        val tintAmount = when {
            reduceTransparency -> 0.22f
            appearance > 1.5f -> 0.012f
            appearance > 0.5f -> 0.075f
            else -> 0.045f
        }
        val blurMix = when {
            reduceTransparency -> 0.48f
            appearance > 1.5f -> 0.07f
            appearance > 0.5f -> 0.16f
            else -> 0.20f
        }
        val shadow = if (appearance > 0.5f && appearance < 1.5f) 0.42f else 0.30f
        shader.setFloatUniform("uRip", rippleAge.coerceIn(0f, 2.4f), rippleStrength.coerceIn(0f, 2.2f), 0f, 0f)
        shader.setFloatUniform("uTintAmt", tintAmount)
        shader.setFloatUniform("uBlurMix", blurMix)
        shader.setFloatUniform("uPress", press.coerceIn(0f, 1f))
        shader.setFloatUniform("uShadow", shadow)
    }
}
