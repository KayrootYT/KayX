package com.kayx.manager.feature.settings

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient

/** Builds the native scene texture sampled by the AGSL glass preview. */
internal fun createKayXGlassStudioBackdrop(
    scene: String,
    custom: Bitmap?,
    panX: Float,
    panY: Float
): Bitmap {
    val width = 720
    val height = 480
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun fill(color: Int) {
        paint.shader = null
        paint.color = color
        paint.style = Paint.Style.FILL
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }
    fun line(color: Int, stroke: Float, path: Path) {
        paint.shader = null
        paint.color = color
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.FILL
    }

    when (scene) {
        "BOTANICAL" -> {
            paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(0xFF0D4794.toInt(), 0xFF1967C2.toInt(), 0xFF0C3973.toInt()),
                null, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            val leaves = listOf(
                floatArrayOf(135f, 115f, -24f), floatArrayOf(555f, 95f, 25f),
                floatArrayOf(205f, 325f, 18f), floatArrayOf(560f, 340f, -20f),
                floatArrayOf(365f, 230f, 8f)
            )
            leaves.forEach { leaf ->
                canvas.save()
                canvas.translate(leaf[0] + panX * .55f, leaf[1] + panY * .55f)
                canvas.rotate(leaf[2])
                paint.shader = LinearGradient(-130f, -45f, 130f, 45f,
                    intArrayOf(0xFFFCA5A5.toInt(), 0xFFB91C1C.toInt(), 0xFF450A0A.toInt()),
                    null, Shader.TileMode.CLAMP)
                canvas.drawOval(RectF(-130f, -45f, 130f, 45f), paint)
                paint.shader = null
                paint.color = 0x66FFFFFF
                paint.strokeWidth = 2f
                canvas.drawLine(-110f, 0f, 110f, 0f, paint)
                canvas.restore()
            }
            val branch = Path().apply {
                moveTo(250f + panX * .35f, -40f + panY * .35f)
                cubicTo(260f, 170f, 440f, 260f, 565f + panX * .35f, 520f + panY * .35f)
            }
            paint.shader = LinearGradient(230f, 0f, 570f, 480f,
                intArrayOf(0xFFA8A29E.toInt(), 0xFF68625D.toInt(), 0xFF292524.toInt()),
                null, Shader.TileMode.CLAMP)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 36f
            paint.strokeCap = Paint.Cap.ROUND
            canvas.drawPath(branch, paint)
            paint.style = Paint.Style.FILL
        }
        "MESH" -> {
            fill(0xFF121624.toInt())
            val glows = listOf(
                floatArrayOf(145f, 130f, 210f) to 0xFF38BDF8.toInt(),
                floatArrayOf(560f, 150f, 220f) to 0xFFF43F5E.toInt(),
                floatArrayOf(330f, 390f, 230f) to 0xFFA855F7.toInt(),
                floatArrayOf(620f, 370f, 180f) to 0xFFF59E0B.toInt()
            )
            glows.forEach { (g, color) ->
                val cx = g[0] + panX
                val cy = g[1] + panY
                paint.shader = RadialGradient(cx, cy, g[2], intArrayOf(color, 0x00000000), null, Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }
            paint.shader = null
            paint.color = 0x2AFFFFFF
            paint.strokeWidth = 1.2f
            for (x in 0..width step 36) canvas.drawLine(x.toFloat(), 0f, x.toFloat(), height.toFloat(), paint)
            for (y in 0..height step 36) canvas.drawLine(0f, y.toFloat(), width.toFloat(), y.toFloat(), paint)
        }
        "AMOLED" -> {
            fill(0xFF000000.toInt())
            paint.shader = SweepGradient(310f + panX, 220f + panY,
                intArrayOf(0xFF0284C7.toInt(),0xFF38BDF8.toInt(),0xFF818CF8.toInt(),0xFF0284C7.toInt()), null)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 22f
            canvas.drawCircle(310f + panX, 220f + panY, 150f, paint)
            paint.shader = SweepGradient(430f + panX, 290f + panY,
                intArrayOf(0xFFF43F5E.toInt(),0xFFFB7185.toInt(),0xFFFBBF24.toInt(),0xFFF43F5E.toInt()), null)
            paint.strokeWidth = 18f
            canvas.drawCircle(430f + panX, 290f + panY, 158f, paint)
            paint.style = Paint.Style.FILL
        }
        "LIGHT" -> {
            fill(0xFFF1F5F9.toInt())
            val blue = Path().apply {
                moveTo(-20f, 390f); cubicTo(170f, -80f, 440f, 560f, 760f, 90f)
            }
            val pink = Path().apply {
                moveTo(-20f, 90f); cubicTo(170f, 520f, 460f, -30f, 760f, 390f)
            }
            line(0x990EA5E9.toInt(), 26f, blue)
            line(0x99F43F5E.toInt(), 22f, pink)
        }
        "CUSTOM" -> {
            fill(0xFF202938.toInt())
            if (custom != null && !custom.isRecycled) {
                val scale = maxOf(width.toFloat() / custom.width, height.toFloat() / custom.height)
                val dw = custom.width * scale
                val dh = custom.height * scale
                val left = (width - dw) / 2f + panX * .4f
                val top = (height - dh) / 2f + panY * .4f
                paint.shader = null
                canvas.drawBitmap(custom, null, RectF(left, top, left + dw, top + dh), paint)
            }
        }
        else -> fill(0xFF123D70.toInt())
    }
    paint.shader = null
    return bitmap
}
