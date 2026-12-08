package io.snapbug.sdk.grpc

import io.snapbug.sdk.network.core.model.BadQualityConfig
import java.io.IOException

/**
 * Applies the inspector's "bad network" profile to an outgoing gRPC message: sleeps for the
 * simulated latency, then returns the error to fail the call with, or null to let it through.
 *
 * gRPC must not throw from sendMessage, so the caller cancels the call with the returned cause
 * instead; the app then sees an ordinary failed call. Body errors cannot be expressed for gRPC.
 */
internal fun executeBadQuality(
    badQualityConfig: BadQualityConfig,
): Throwable? {
    if (badQualityConfig.latency.shouldSimulateLatency()) {
        try {
            Thread.sleep(badQualityConfig.latency.getRandomLatency())
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
    return failureIfNeeded(badQualityConfig)
}

internal fun failureIfNeeded(
    badQualityConfig: BadQualityConfig,
): Throwable? {
    if (!badQualityConfig.shouldFail()) return null
    val selectedError = badQualityConfig.selectRandomError() ?: return null
    return when (val t = selectedError.type) {
        is BadQualityConfig.Error.Type.Body -> null // not possible for grpc
        is BadQualityConfig.Error.Type.ErrorThrow -> t.generate() ?: IOException("Snapbug: simulated network failure")
    }
}
