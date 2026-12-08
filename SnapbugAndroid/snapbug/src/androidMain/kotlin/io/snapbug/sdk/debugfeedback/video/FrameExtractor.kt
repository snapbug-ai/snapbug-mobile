package io.snapbug.sdk.debugfeedback.video

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import java.io.ByteArrayOutputStream

/**
 * Extracts frames from an MP4 video file at specified timestamps.
 * Uses MediaMetadataRetriever (no ffmpeg needed).
 */
object FrameExtractor {

    data class ExtractedFrame(
        val timestampMs: Long,
        val jpegBytes: ByteArray,
    )

    /**
     * Extract frames at given timestamps. Always includes first and last frame.
     * Deduplicates within 200ms window.
     *
     * @param videoPath Path to MP4 file
     * @param markerTimestampsMs User-selected marker positions
     * @return List of extracted frames as JPEG bytes
     */
    fun extractFrames(
        videoPath: String,
        markerTimestampsMs: List<Long>,
    ): List<ExtractedFrame> {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoPath)
            val durationMs = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: return emptyList()

            // Build timestamp list: first frame + markers + last frame
            val timestamps = mutableListOf(0L)
            timestamps.addAll(markerTimestampsMs.map { it.coerceIn(0, durationMs) })
            if (durationMs > 100) timestamps.add(durationMs - 100)

            // Deduplicate within 200ms window, sort
            val deduplicated = timestamps
                .sorted()
                .fold(mutableListOf<Long>()) { acc, ts ->
                    if (acc.isEmpty() || ts - acc.last() > 200) acc.add(ts)
                    acc
                }

            deduplicated.mapNotNull { ts ->
                val bitmap = retriever.getFrameAtTime(
                    ts * 1000, // microseconds
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                ) ?: return@mapNotNull null

                // Scale down to max 1280px
                val scaled = scaleBitmap(bitmap, 1280)
                val stream = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 90, stream)
                if (scaled !== bitmap) scaled.recycle()
                bitmap.recycle()

                ExtractedFrame(ts, stream.toByteArray())
            }
        } catch (e: Exception) {
            android.util.Log.e("FrameExtractor", "Failed to extract frames", e)
            emptyList()
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * Get video duration in milliseconds.
     */
    fun getDurationMs(videoPath: String): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoPath)
            retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_DURATION
            )?.toLongOrNull() ?: 0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scaleBitmap(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val scale = maxDim.toFloat() / maxOf(w, h)
        return Bitmap.createScaledBitmap(bitmap, (w * scale).toInt(), (h * scale).toInt(), true)
    }
}
