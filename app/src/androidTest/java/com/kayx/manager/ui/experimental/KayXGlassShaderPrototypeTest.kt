package com.kayx.manager.ui.experimental

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KayXGlassShaderPrototypeTest {
    @Test
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun shaderCompilesAndRendersAgainstProvidedBackdrop() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val backdrop = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val backdropCanvas = Canvas(backdrop)
        backdropCanvas.drawColor(android.graphics.Color.rgb(40, 110, 180))
        val sourcePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(230, 80, 45)
        }
        backdropCanvas.drawCircle(48f, 48f, 22f, sourcePaint)

        val shader = KayXGlassShaderPrototype.create(
            backdrop = backdrop,
            widthPx = 96f,
            heightPx = 96f,
            radiusPx = 22f,
            symbolColor = Color(0xFFE6502D),
            refractionPx = 3f
        )
        val output = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
        Canvas(output).drawRect(0f, 0f, 96f, 96f, paint)

        val centerPixel = output.getPixel(48, 48)
        val cornerPixel = output.getPixel(0, 0)
        assertTrue("Shader output must be non-transparent", android.graphics.Color.alpha(centerPixel) > 0)
        assertTrue("Shader must preserve spatial backdrop detail", centerPixel != cornerPixel)

        output.recycle()
        backdrop.recycle()
    }
}
