package com.kayx.manager.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Native Compose material port of 12.html: raised clear crystal, stepped wall,
 * double optical bevel, top specular reflection and a colored inner-lens glow. */
@Composable
fun Tile3D(
    modifier: Modifier,
    color: Color,
    corner: Dp = 11.dp,
    rotationY: Float = 0f,
    content: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier.graphicsLayer { this.rotationY = rotationY; cameraDistance = 18f * density }
            .drawBehind {
                val r = corner.toPx()
                val w = size.width
                val h = size.height
                val d = (size.minDimension * .10f).coerceAtMost(4.dp.toPx())
                val fh = (h - d).coerceAtLeast(0f)
                val face = Size(w, fh)
                val dark = lerp(color, Color.Black, .56f)
                val mid = lerp(color, Color.Black, .28f)

                // Thick stepped lower wall and dark crystal side.
                drawRoundRect(
                    Brush.verticalGradient(listOf(lerp(color, Color.White, .38f), mid, dark), d, h),
                    Offset(0f, d), Size(w, h - d), CornerRadius(r)
                )
                drawRoundRect(
                    Brush.verticalGradient(listOf(Color.White.copy(.48f), mid.copy(.76f), dark), d, h),
                    Offset(0f, d), Size(w, h - d), CornerRadius(r),
                    style = Stroke((size.minDimension * .035f).coerceAtLeast(1.dp.toPx()))
                )

                // Clear glass face: transparent gradients rather than a flat colored square.
                drawRoundRect(
                    Brush.radialGradient(
                        listOf(Color.White.copy(.34f), Color.White.copy(.12f), color.copy(.12f), Color.Transparent),
                        Offset(w * .24f, fh * .12f), size.maxDimension * .92f
                    ), Offset.Zero, face, CornerRadius(r)
                )
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(.20f), Color.White.copy(.055f), color.copy(.12f)),
                        Offset.Zero, Offset(w, fh)
                    ), Offset.Zero, face, CornerRadius(r)
                )
                // Curved top sheen and colored lower reflection.
                drawRoundRect(
                    Brush.radialGradient(
                        listOf(Color.White.copy(.46f), Color.White.copy(.13f), Color.Transparent),
                        Offset(w * .5f, fh * .015f), w * .78f
                    ), Offset(w * .035f, fh * .025f), Size(w * .93f, fh * .54f), CornerRadius(r * .88f)
                )
                drawRoundRect(
                    Brush.radialGradient(
                        listOf(color.copy(.34f), color.copy(.12f), Color.Transparent),
                        Offset(w * .5f, fh * .94f), w * .72f
                    ), Offset.Zero, face, CornerRadius(r)
                )
                // Bright outer rim and inset glass wall.
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(.88f), Color.White.copy(.28f), color.copy(.42f)),
                        Offset.Zero, Offset(w, fh)
                    ), Offset.Zero, face, CornerRadius(r),
                    style = Stroke((size.minDimension * .026f).coerceAtLeast(.8.dp.toPx()))
                )
                drawRoundRect(
                    Brush.linearGradient(
                        listOf(Color.White.copy(.50f), Color.White.copy(.10f), Color.Black.copy(.24f)),
                        Offset.Zero, Offset(w, fh)
                    ), Offset(w * .055f, fh * .055f), Size(w * .89f, fh * .87f),
                    CornerRadius(r * .78f), style = Stroke((size.minDimension * .012f).coerceAtLeast(.55.dp.toPx()))
                )
                drawLine(
                    Brush.horizontalGradient(listOf(Color.Transparent, Color.White.copy(.82f), Color.White.copy(.20f), Color.Transparent)),
                    Offset(w * .17f, 1.dp.toPx()), Offset(w * .83f, 1.dp.toPx()),
                    strokeWidth = (size.minDimension * .025f).coerceAtLeast(.8.dp.toPx())
                )
                drawLine(color.copy(.72f), Offset(w * .22f, fh - 1.dp.toPx()), Offset(w * .78f, fh - 1.dp.toPx()), 1.dp.toPx())
            }
            .padding(bottom = 3.dp),
        contentAlignment = Alignment.Center,
        content = content
    )
}

/** Shared raised enamel glyph + crystal housing, used by every existing Icon3D call site. */
@Composable
fun Icon3D(
    icon: ImageVector,
    color: Color,
    size: Dp = 40.dp,
    flip: Boolean = false,
    contentDescription: String? = null
) {
    val rotation by animateFloatAsState(
        if (flip) 360f else 0f,
        spring(dampingRatio = .68f, stiffness = Spring.StiffnessMedium),
        label = "kayx-crystal-icon-rotation"
    )
    val scale by animateFloatAsState(
        if (flip) .92f else 1f,
        spring(dampingRatio = .52f, stiffness = Spring.StiffnessHigh),
        label = "kayx-crystal-icon-scale"
    )
    Tile3D(
        Modifier.size(size)
            .shadow(size * .22f, androidx.compose.foundation.shape.RoundedCornerShape(size * .28f), clip = false)
            .graphicsLayer { scaleX = scale; scaleY = scale },
        color, size * .28f, rotation
    ) {
        val glyph = size * .62f
        val dark = lerp(color, Color.Black, .62f)
        val mid = lerp(color, Color.White, .12f)
        val bright = lerp(color, Color.White, .76f)
        Box(Modifier.size(glyph * 1.45f).drawBehind {
            drawCircle(
                Brush.radialGradient(
                    listOf(color.copy(.44f), color.copy(.16f), Color.Transparent),
                    radius = size.toPx() * .50f
                )
            )
        })
        Icon(icon, null, Modifier.size(glyph).offset(1.1.dp, 2.7.dp), tint = Color.Black.copy(.58f))
        Icon(icon, null, Modifier.size(glyph).offset(.7.dp, 1.9.dp), tint = dark)
        Icon(icon, null, Modifier.size(glyph).offset(.25.dp, 1.dp), tint = mid)
        Icon(icon, null, Modifier.size(glyph), tint = bright)
        Icon(icon, contentDescription, Modifier.size(glyph).offset(-.35.dp, -.55.dp), tint = Color.White.copy(.58f))
    }
}


/**
 * Individually authored vector glyph inside the same optical-crystal housing.
 * Unlike Icon3D(ImageVector), the artwork itself is a dedicated drawable asset
 * with its own paths, color treatment and highlights.
 */
@Composable
fun CrystalAssetIcon3D(
    drawableRes: Int,
    color: Color,
    size: Dp = 44.dp,
    contentDescription: String? = null
) {
    Tile3D(
        modifier = Modifier
            .size(size)
            .shadow(
                size * .16f,
                androidx.compose.foundation.shape.RoundedCornerShape(size * .28f),
                clip = false
            ),
        color = color,
        corner = size * .28f
    ) {
        Image(
            painter = painterResource(drawableRes),
            contentDescription = contentDescription,
            modifier = Modifier.size(size * .59f)
        )
    }
}
