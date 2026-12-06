package com.kayx.manager.ui.experimental

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelCopy
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kayx.manager.MainActivity
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class KayXGlassShaderPrototypeTest {
    @Test
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun shaderCompilesAndRendersAgainstProvidedBackdrop() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)

        val sizePx = 192
        val backdrop = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        Canvas(backdrop).apply {
            drawColor(android.graphics.Color.rgb(40, 110, 180))
            drawCircle(
                sizePx / 2f,
                sizePx / 2f,
                44f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.rgb(230, 80, 45)
                }
            )
        }

        val runtimeShader = KayXGlassShaderPrototype.create(
            backdrop = backdrop,
            widthPx = sizePx.toFloat(),
            heightPx = sizePx.toFloat(),
            radiusPx = 44f,
            symbolColor = Color(0xFFE6502D),
            refractionPx = 3f
        )
        val drawObserved = CountDownLatch(1)
        val hardwareCanvasObserved = AtomicBoolean(false)
        val scenario = ActivityScenario.launch(MainActivity::class.java)

        try {
            lateinit var shaderView: View
            scenario.onActivity { activity ->
                shaderView = object : View(activity) {
                    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = runtimeShader
                    }

                    override fun onDraw(canvas: Canvas) {
                        super.onDraw(canvas)
                        hardwareCanvasObserved.set(canvas.isHardwareAccelerated)
                        canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx.toFloat(), shaderPaint)
                        drawObserved.countDown()
                    }
                }
                activity.window.setBackgroundDrawableResource(android.R.color.black)
                activity.setContentView(
                    shaderView,
                    FrameLayout.LayoutParams(sizePx, sizePx, Gravity.CENTER)
                )
                shaderView.invalidate()
            }

            assertTrue("Shader view did not draw in time", drawObserved.await(15, TimeUnit.SECONDS))
            assertTrue(
                "RuntimeShader must be drawn by a hardware-accelerated Canvas",
                hardwareCanvasObserved.get()
            )

            val capturedWindow = AtomicInteger(PixelCopy.ERROR_UNKNOWN)
            val captureDone = CountDownLatch(1)
            val screenBitmap = Bitmap.createBitmap(
                scenario.getState().let { state ->
                    var width = 0
                    var height = 0
                    scenario.onActivity { activity ->
                        width = activity.window.decorView.width
                        height = activity.window.decorView.height
                    }
                    width
                },
                scenario.getState().let {
                    var height = 0
                    scenario.onActivity { activity -> height = activity.window.decorView.height }
                    height
                },
                Bitmap.Config.ARGB_8888
            )

            scenario.onActivity { activity ->
                // PixelCopy reads the already-composited hardware window buffer, not a software Bitmap Canvas.
                PixelCopy.request(
                    activity.window,
                    screenBitmap,
                    { result ->
                        capturedWindow.set(result)
                        captureDone.countDown()
                    },
                    Handler(Looper.getMainLooper())
                )
            }
            assertTrue("PixelCopy did not finish in time", captureDone.await(10, TimeUnit.SECONDS))
            assertTrue("PixelCopy failed with code ${capturedWindow.get()}", capturedWindow.get() == PixelCopy.SUCCESS)

            val location = IntArray(2)
            scenario.onActivity { shaderView.getLocationInWindow(location) }
            val center = screenBitmap.getPixel(location[0] + sizePx / 2, location[1] + sizePx / 2)
            val corner = screenBitmap.getPixel(location[0] + 4, location[1] + 4)
            assertTrue("Captured shader output must be visible", android.graphics.Color.alpha(center) > 0)
            assertNotEquals("Shader output must preserve spatial backdrop detail", center, corner)

            screenBitmap.recycle()
        } finally {
            scenario.close()
            backdrop.recycle()
        }
    }
}
