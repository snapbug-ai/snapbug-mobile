package io.snapbug.sdk.lite

import io.snapbug.reportcore.DeliveryOutcome

/** What both platforms' lite agree on about the License Server inbox (`POST /api/inbox`). */
internal object LiteInbox {
    const val DEFAULT_SERVER = "https://license.snapbug.ai"

    /** A valid ingest key always starts with this prefix; anything else is treated as absent. */
    const val INGEST_KEY_PREFIX = "sb_pub_"

    /**
     * Drives [io.snapbug.reportcore.ReportQueue] retries: 2xx is the only
     * [DeliveryOutcome.Delivered]; 4xx other than 408/429 is [DeliveryOutcome.Rejected] (a
     * malformed or unauthenticated request never succeeds by retrying); 3xx (redirects are
     * never followed), 408, 429 and 5xx are transient [DeliveryOutcome.Failed].
     */
    fun outcome(code: Int, reportId: String): DeliveryOutcome = when {
        code in 200..299 -> DeliveryOutcome.Delivered(taskId = reportId)
        code in 300..399 -> DeliveryOutcome.Failed("http_$code")
        code == 408 || code == 429 -> DeliveryOutcome.Failed("http_$code")
        code in 400..499 -> DeliveryOutcome.Rejected("http_$code")
        else -> DeliveryOutcome.Failed("http_$code")
    }
}
