package io.snapbug.recorder.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

actual class ScreenCapture(
    private val context: Context,
    private val mediaProjection: MediaProjection,
) {
    actual suspend fun capture(): ByteArray? {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        val metrics = android.util.DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val density = metrics.densityDpi

        return suspendCancellableCoroutine { cont ->
            val imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            var virtualDisplay: VirtualDisplay? = null
            val handler = Handler(Looper.getMainLooper())

            imageReader.setOnImageAvailableListener({ reader ->
                var image: Image? = null
                try {
                    image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val rowStride = plane.rowStride
                    val pixelStride = plane.pixelStride
                    val rowPadding = rowStride - pixelStride * width

                    val bitmap = Bitmap.createBitmap(
                        width + rowPadding / pixelStride, height,
                        Bitmap.Config.ARGB_8888,
                    )
                    bitmap.copyPixelsFromBuffer(buffer)

                    val cropped = if (rowPadding > 0) {
                        Bitmap.createBitmap(bitmap, 0, 0, width, height).also { bitmap.recycle() }
                    } else bitmap

                    // Scale down to max 1280px
                    val maxDim = 1280
                    val scaled = if (width > maxDim || height > maxDim) {
                        val scale = maxDim.toFloat() / maxOf(width, height)
                        val sw = (width * scale).toInt()
                        val sh = (height * scale).toInt()
                        Bitmap.createScaledBitmap(cropped, sw, sh, true).also { cropped.recycle() }
                    } else cropped

                    val stream = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 85, stream)
                    scaled.recycle()

                    cont.resume(stream.toByteArray())
                } catch (e: Exception) {
                    cont.resume(null)
                } finally {
                    image?.close()
                    virtualDisplay?.release()
                    imageReader.close()
                }
            }, handler)

            virtualDisplay = mediaProjection.createVirtualDisplay(
                "RecorderScreenCapture",
                width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                imageReader.surface,
                null, null,
            )

            cont.invokeOnCancellation {
                virtualDisplay?.release()
                imageReader.close()
            }
        }
    }
}
