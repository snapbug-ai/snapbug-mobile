package io.snapbug.artboard.android

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.media.ImageReader
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import org.robolectric.RuntimeEnvironment
import kotlin.math.roundToInt

/** Снимок экрана и сколько окон на нём было. */
internal class WindowShot(val bitmap: Bitmap, val windows: Int)

/**
 * Снимок всех окон приложения одной картинкой — экран, диалог и нижний лист поверх него с
 * затемнением, как на устройстве. Корни окон — из `WindowManagerGlobal`: публичного списка окон в
 * Android нет, а под Robolectric поля фреймворка доступны.
 *
 * Рисуется аппаратно (`RenderNode` → `HardwareRenderer` → `ImageReader`), как на устройстве:
 * на программном холсте библиотеки размытия (Haze) уходят в RenderScript, которому под Robolectric
 * нужен недоступный Surface, и кадр падает.
 *
 * API 29+ без проверок: код работает только под Robolectric с SDK из `ArtboardAndroidRender`, а
 * minSdk у AAR низкий, чтобы не спорить с minSdk клиента при слиянии манифеста юнит-тестов.
 */
@SuppressLint("NewApi")
internal object WindowCapture {
    fun capture(): WindowShot {
        val metrics = RuntimeEnvironment.getApplication().resources.displayMetrics
        val screen = Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
        val windows = roots().filter { (view, _) ->
            view.isAttachedToWindow && view.visibility == View.VISIBLE && view.width > 0 && view.height > 0
        }
        check(windows.isNotEmpty()) { "на экране нет ни одного окна" }
        val node = RenderNode("snapbug-artboard").apply { setPosition(0, 0, screen.width(), screen.height()) }
        val canvas = node.beginRecording()
        try {
            for ((view, params) in windows) {
                if (params.flags and WindowManager.LayoutParams.FLAG_DIM_BEHIND != 0) {
                    canvas.drawColor(android.graphics.Color.argb((params.dimAmount * 255).roundToInt(), 0, 0, 0))
                }
                // Окно во весь экран встаёт в угол, остальные — по своей гравитации, как у WindowManager.
                val frame = Rect()
                Gravity.apply(params.gravity, view.width, view.height, screen, params.x, params.y, frame)
                canvas.save()
                canvas.translate(frame.left.toFloat(), frame.top.toFloat())
                view.draw(canvas)
                canvas.restore()
            }
        } finally {
            node.endRecording()
        }
        val bitmap = render(node, screen.width(), screen.height())
        return WindowShot(bitmap, windows.size)
    }

    private fun render(node: RenderNode, width: Int, height: Int): Bitmap {
        val reader = ImageReader.newInstance(
            width, height, PixelFormat.RGBA_8888, 1,
            HardwareBuffer.USAGE_CPU_READ_OFTEN or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT,
        )
        val renderer = HardwareRenderer()
        try {
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            reader.acquireNextImage().use { image ->
                val plane = image.planes[0]
                // Строка буфера может быть шире картинки — лишнее отрезается.
                val padded = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, height, Bitmap.Config.ARGB_8888)
                padded.copyPixelsFromBuffer(plane.buffer)
                return if (padded.width == width) padded else Bitmap.createBitmap(padded, 0, 0, width, height)
            }
        } finally {
            renderer.destroy()
            reader.close()
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun roots(): List<Pair<View, WindowManager.LayoutParams>> {
        val global = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        fun <T> field(name: String): List<T> = global.javaClass.getDeclaredField(name)
            .apply { isAccessible = true }
            .get(global)
            .let { synchronized(it) { ArrayList(it as List<T>) } }
        val views = field<View>("mViews")
        val params = field<WindowManager.LayoutParams>("mParams")
        return views.zip(params)
    }
}
