package com.kayx.manager.ui.experimental

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.PixelCopy
import android.view.View
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kayx.manager.MainActivity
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
    fun shaderCompilesRendersAndRefractsBackdropOnHardwareCanvas() {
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
            // A narrow high-contrast stripe near the glass edge makes the
            // refractive displacement observable instead of merely checking
            // that the shader can copy a non-uniform backdrop.
            drawRect(
                8f,
                0f,
                16f,
                sizePx.toFloat(),
                Paint().apply { color = android.graphics.Color.rgb(245, 220, 35) }
            )
        }

        val runtimeShader = KayXGlassShaderPrototype.create(
            backdrop = backdrop,
            widthPx = sizePx.toFloat(),
            heightPx = sizePx.toFloat(),
            radiusPx = 44f,
            symbolColor = Color(0xFFE6502D),
            refractionPx = 8f
        )
        val drawObserved = CountDownLatch(1)
        val hardwareCanvasObserved = AtomicBoolean(false)
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        val viewLocation = IntArray(2)
        var shaderView: View? = null
        var capturedIcon: Bitmap? = null

        try {
            scenario.onActivity { activity ->
                val view = object : View(activity) {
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
                shaderView = view
                activity.window.setBackgroundDrawableResource(android.R.color.black)
                activity.setContentView(
                    view,
                    FrameLayout.LayoutParams(sizePx, sizePx, Gravity.CENTER)
                )
                view.invalidate()
            }

            assertTrue("Shader view did not draw in time", drawObserved.await(15, TimeUnit.SECONDS))
            assertTrue(
                "RuntimeShader must be drawn by a hardware-accelerated Canvas",
                hardwareCanvasObserved.get()
            )

            val capturedWindow = AtomicInteger(PixelCopy.ERROR_UNKNOWN)
            val captureDone = CountDownLatch(1)
            capturedIcon = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)

            scenario.onActivity { activity ->
                // Capture only the shader view from the composited hardware window buffer.
                shaderView!!.getLocationInWindow(viewLocation)
                val sourceRect = Rect(
                    viewLocation[0],
                    viewLocation[1],
                    viewLocation[0] + sizePx,
                    viewLocation[1] + sizePx
                )
                PixelCopy.request(
                    activity.window,
                    sourceRect,
                    capturedIcon!!,
                    { result ->
                        capturedWindow.set(result)
                        captureDone.countDown()
                    },
                    Handler(Looper.getMainLooper())
                )
            }
            assertTrue("PixelCopy did not finish in time", captureDone.await(10, TimeUnit.SECONDS))
            assertTrue(
                "PixelCopy failed with code ${capturedWindow.get()}",
                capturedWindow.get() == PixelCopy.SUCCESS
            )

            val output = capturedIcon!!
            val center = output.getPixel(sizePx / 2, sizePx / 2)
            val corner = output.getPixel(4, 4)
            val refractedEdge = output.getPixel(10, sizePx / 2)
            val originalEdge = backdrop.getPixel(10, sizePx / 2)
            assertTrue("Captured shader output must be visible", android.graphics.Color.alpha(center) > 0)
            assertNotEquals("Shader output must preserve spatial backdrop detail", center, corner)
            assertNotEquals(
                "Glass edge must displace the high-contrast backdrop stripe",
                originalEdge,
                refractedEdge
            )
        } finally {
            capturedIcon?.recycle()
            scenario.close()
            backdrop.recycle()
        }
    }
}
