package io.snapbug.sdk.lite

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import io.snapbug.reportcore.ScreenshotScale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val TAG = "SnapbugLite"

/** Outcome of one capture attempt — [TIMED_OUT] is kept distinct from [FAILED] because it is
 *  the one case where recycling the destination [Bitmap] would be unsafe (see [LiteScreenshot.capture]). */
private enum class CaptureOutcome { SUCCESS, FAILED, TIMED_OUT }

/**
 * Captures the current window contents of [activity]. A twin of `:snapbug`'s
 * `ScreenshotCapture.kt` (`:snapbug`, which `snapbug-lite` must never depend on).
 * `PixelCopy.request(Window)` leaves every [SurfaceView] — video, maps, camera, a Flutter/React
 * Native render surface — as a transparent hole, so each visible one is copied on its own and
 * the window capture is laid over it: the UI drawn above a video stays in the shot. Downscaling (see [ScreenshotScale], shared with `debug-feedback`)
 * IS needed — a full-resolution decorView capture, encoded twice (original + annotated) by
 * [LiteReportActivity], can alone exceed the inbox's 10 MiB limit.
 *
 * Blocks the calling thread for up to 2 seconds waiting for the capture to finish — callers
 * (see [LiteController.report]) must never invoke this from the main thread.
 */
internal object LiteScreenshot {

    fun capture(activity: Activity): Bitmap? {
        val decorView = activity.window?.decorView ?: return null
        val width = decorView.width
        val height = decorView.height
        if (width <= 0 || height <= 0) {
            Log.w(TAG, "LiteScreenshot: decorView has zero size, skipping")
            return null
        }

        val fullBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val outcome = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                pixelCopyIntoBitmap(activity, fullBitmap)
            } else {
                @Suppress("DEPRECATION")
                legacyDrawIntoBitmap(decorView, fullBitmap)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "LiteScreenshot: capture failed", t)
            CaptureOutcome.FAILED
        }
        return when (outcome) {
            CaptureOutcome.SUCCESS -> downscaleIfNeeded(fullBitmap, width, height)
            CaptureOutcome.FAILED -> {
                fullBitmap.recycle()
                null
            }
            CaptureOutcome.TIMED_OUT -> {
                // The posted Handler callback (PixelCopy's async request, or the legacy draw) is
                // still pending somewhere and MAY still write into `fullBitmap` after we return —
                // recycling it here would race that write (native crash / corrupted memory).
                // Deliberately leaked instead: a timeout is rare, and the leaked bitmap is
                // bounded (one decorView-sized ARGB_8888 buffer) and garbage-collectable once
                // the pending callback (eventually) finishes with it.
                Log.w(TAG, "LiteScreenshot: capture timed out; not recycling — a pending request may still write into it")
                null
            }
        }
    }

    /** Scales [fullBitmap] down to [ScreenshotScale]'s cap, recycling the full-resolution one
     *  once the smaller copy exists — a no-op (same instance returned) when already within
     *  bounds. */
    private fun downscaleIfNeeded(fullBitmap: Bitmap, width: Int, height: Int): Bitmap {
        val (targetWidth, targetHeight) = ScreenshotScale.targetSize(width, height)
        if (targetWidth == width && targetHeight == height) return fullBitmap
        return Bitmap.createScaledBitmap(fullBitmap, targetWidth, targetHeight, true).also {
            fullBitmap.recycle()
        }
    }

    private fun pixelCopyIntoBitmap(activity: Activity, dst: Bitmap): CaptureOutcome {
        val window = activity.window ?: return CaptureOutcome.FAILED
        val outcome = awaitPixelCopy("window") { listener, handler -> PixelCopy.request(window, dst, listener, handler) }
        if (outcome == CaptureOutcome.SUCCESS) underlaySurfaces(window.decorView, dst)
        return outcome
    }

    /** Draws every visible [SurfaceView] into the holes the window capture left for it. The
     *  window pixels go on top, so whatever the app draws over a video stays visible. */
    private fun underlaySurfaces(decorView: View, shot: Bitmap) {
        val surfaces = onMain { visibleSurfaces(decorView) } ?: return
        if (surfaces.isEmpty()) return
        val canvas = Canvas(shot)
        val windowLayer = shot.copy(Bitmap.Config.ARGB_8888, false)
        canvas.drawColor(android.graphics.Color.BLACK)
        for ((surface, x, y) in surfaces) {
            val bitmap = Bitmap.createBitmap(surface.width, surface.height, Bitmap.Config.ARGB_8888)
            when (awaitPixelCopy("SurfaceView") { listener, handler -> PixelCopy.request(surface, bitmap, listener, handler) }) {
                CaptureOutcome.SUCCESS -> {
                    canvas.drawBitmap(bitmap, x.toFloat(), y.toFloat(), null)
                    bitmap.recycle()
                }
                CaptureOutcome.FAILED -> bitmap.recycle()
                // Same reasoning as in [capture]: a pending copy may still write into it.
                CaptureOutcome.TIMED_OUT -> Unit
            }
        }
        canvas.drawBitmap(windowLayer, 0f, 0f, null)
        windowLayer.recycle()
    }

    /** Shown, non-empty [SurfaceView]s under [root] with their position in the window. Main thread. */
    private fun visibleSurfaces(root: View): List<Triple<SurfaceView, Int, Int>> {
        val found = mutableListOf<Triple<SurfaceView, Int, Int>>()
        fun walk(view: View) {
            if (!view.isShown) return
            if (view is SurfaceView && view.width > 0 && view.height > 0 && view.holder.surface.isValid) {
                val location = IntArray(2)
                view.getLocationInWindow(location)
                found += Triple(view, location[0], location[1])
            }
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(root)
        return found
    }

    private fun <T> onMain(block: () -> T): T? {
        val latch = CountDownLatch(1)
        var result: T? = null
        Handler(Looper.getMainLooper()).post {
            try {
                result = block()
            } catch (t: Throwable) {
                Log.e(TAG, "LiteScreenshot: main-thread step failed", t)
            } finally {
                latch.countDown()
            }
        }
        return if (latch.await(2, TimeUnit.SECONDS)) result else null
    }

    /** Starts one PixelCopy on the main thread and waits up to 2 s for its result. */
    private fun awaitPixelCopy(
        what: String,
        request: (PixelCopy.OnPixelCopyFinishedListener, Handler) -> Unit,
    ): CaptureOutcome {
        val latch = CountDownLatch(1)
        var success = false
        val handler = Handler(Looper.getMainLooper())
        handler.post {
            try {
                request({ result ->
                    success = result == PixelCopy.SUCCESS
                    if (!success) Log.w(TAG, "LiteScreenshot: PixelCopy ($what) failed: $result")
                    latch.countDown()
                }, handler)
            } catch (t: Throwable) {
                // The request never actually started — the bitmap was never handed to PixelCopy,
                // safe to treat as an ordinary (recyclable) failure.
                Log.e(TAG, "LiteScreenshot: PixelCopy.request ($what) threw", t)
                latch.countDown()
            }
        }
        val completedInTime = latch.await(2, TimeUnit.SECONDS)
        return when {
            !completedInTime -> CaptureOutcome.TIMED_OUT
            success -> CaptureOutcome.SUCCESS
            else -> CaptureOutcome.FAILED
        }
    }

    @Suppress("DEPRECATION")
    private fun legacyDrawIntoBitmap(decorView: View, dst: Bitmap): CaptureOutcome {
        val latch = CountDownLatch(1)
        var success = false
        Handler(Looper.getMainLooper()).post {
            try {
                val canvas = Canvas(dst)
                decorView.draw(canvas)
                success = true
            } catch (t: Throwable) {
                Log.e(TAG, "LiteScreenshot: legacy draw failed", t)
            } finally {
                latch.countDown()
            }
        }
        val completedInTime = latch.await(2, TimeUnit.SECONDS)
        return when {
            !completedInTime -> CaptureOutcome.TIMED_OUT
            success -> CaptureOutcome.SUCCESS
            else -> CaptureOutcome.FAILED
        }
    }
}
