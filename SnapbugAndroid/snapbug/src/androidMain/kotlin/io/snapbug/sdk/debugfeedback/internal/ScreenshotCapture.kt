package io.snapbug.sdk.debugfeedback.internal

import android.app.Activity
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import io.snapbug.reportcore.ScreenshotScale
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val TAG = "SnapbugDebugFeedback"

internal object ScreenshotCapture {

    /**
     * Captures the current window contents to a PNG file in the app cache.
     *
     * Uses [PixelCopy] on API 26+ (available via `PixelCopy.request(Window, ...)`)
     * and falls back to the legacy [View.getDrawingCache] path on older devices.
     *
     * Blocks up to 2 seconds waiting for the capture to finish. Must **not** be
     * called from the UI thread — [send] already dispatches to `Dispatchers.IO`.
     *
     * Returns `null` if capture fails.
     */
    fun capture(activity: Activity, taskId: String): File? {
        val decorView = activity.window?.decorView ?: return null
        val width = decorView.width
        val height = decorView.height
        if (width <= 0 || height <= 0) {
            Log.w(TAG, "decorView has zero size, skipping screenshot")
            return null
        }

        // Capture at full resolution then scale down to max 1280px on longest side
        val fullBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

        return try {
            val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                // Try SurfaceView first (Flutter/RN render into SurfaceView,
                // which PixelCopy(Window) cannot capture — produces black screen)
                val surfaceView = findSurfaceView(decorView)
                if (surfaceView != null) {
                    pixelCopyFromSurface(surfaceView, fullBitmap)
                } else {
                    pixelCopyIntoBitmap(activity, fullBitmap)
                }
            } else {
                legacyDrawIntoBitmap(decorView, fullBitmap)
            }
            if (!ok) return null

            val (sw, sh) = ScreenshotScale.targetSize(width, height)
            val bitmap = if (sw != width || sh != height) {
                Bitmap.createScaledBitmap(fullBitmap, sw, sh, true).also {
                    fullBitmap.recycle()
                }
            } else fullBitmap

            val dir = File(activity.cacheDir, "snapbug-debug-feedback").apply { mkdirs() }
            val file = File(dir, "$taskId.jpg")
            try {
                FileOutputStream(file).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 85, fos)
                }
            } finally {
                if (bitmap !== fullBitmap) bitmap.recycle()
            }
            file
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to capture screenshot", t)
            null
        } finally {
            if (!fullBitmap.isRecycled) fullBitmap.recycle()
        }
    }

    private fun pixelCopyIntoBitmap(activity: Activity, dst: Bitmap): Boolean {
        val window = activity.window ?: return false
        val latch = CountDownLatch(1)
        var success = false
        val handler = Handler(Looper.getMainLooper())
        handler.post {
            try {
                PixelCopy.request(
                    window,
                    dst,
                    { result ->
                        success = result == PixelCopy.SUCCESS
                        if (!success) Log.w(TAG, "PixelCopy failed: $result")
                        latch.countDown()
                    },
                    handler,
                )
            } catch (t: Throwable) {
                Log.e(TAG, "PixelCopy.request threw", t)
                latch.countDown()
            }
        }
        return latch.await(2, TimeUnit.SECONDS) && success
    }

    /**
     * Captures from a [SurfaceView] directly. This is required for Flutter and
     * React Native apps where the UI is rendered into a SurfaceView that
     * `PixelCopy.request(Window, ...)` cannot see.
     */
    private fun pixelCopyFromSurface(surfaceView: SurfaceView, dst: Bitmap): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val latch = CountDownLatch(1)
        var success = false
        val handler = Handler(Looper.getMainLooper())
        handler.post {
            try {
                PixelCopy.request(
                    surfaceView,
                    dst,
                    { result ->
                        success = result == PixelCopy.SUCCESS
                        if (!success) Log.w(TAG, "PixelCopy from SurfaceView failed: $result")
                        latch.countDown()
                    },
                    handler,
                )
            } catch (t: Throwable) {
                Log.e(TAG, "PixelCopy.request(SurfaceView) threw", t)
                latch.countDown()
            }
        }
        return latch.await(2, TimeUnit.SECONDS) && success
    }

    /** Recursively finds the first [SurfaceView] in the view hierarchy. */
    private fun findSurfaceView(view: View): SurfaceView? {
        if (view is SurfaceView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = findSurfaceView(view.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun legacyDrawIntoBitmap(decorView: View, dst: Bitmap): Boolean {
        val latch = CountDownLatch(1)
        var success = false
        Handler(Looper.getMainLooper()).post {
            try {
                val canvas = android.graphics.Canvas(dst)
                decorView.draw(canvas)
                success = true
            } catch (t: Throwable) {
                Log.e(TAG, "legacy draw failed", t)
            } finally {
                latch.countDown()
            }
        }
        return latch.await(2, TimeUnit.SECONDS) && success
    }
}
