package io.snapbug.sdk.debugfeedback.recorder

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonClassDiscriminator

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@Serializable
@JsonClassDiscriminator("kind")
sealed interface TimelineEvent {
    val tsMs: Long
    val screen: String?

    @Serializable
    @SerialName("tap")
    data class Tap(
        override val tsMs: Long,
        override val screen: String?,
        val x: Int,
        val y: Int,
        val target: String?,
    ) : TimelineEvent

    @Serializable
    @SerialName("navigation")
    data class Navigation(
        override val tsMs: Long,
        override val screen: String?,
        val from: String?,
        val to: String?,
    ) : TimelineEvent

    @Serializable
    @SerialName("lifecycle")
    data class Lifecycle(
        override val tsMs: Long,
        override val screen: String?,
        val event: String,
        val activity: String,
    ) : TimelineEvent

    @Serializable
    @SerialName("network")
    data class Network(
        override val tsMs: Long,
        override val screen: String?,
        val method: String,
        val url: String,
        val status: Int?,
        val durationMs: Long?,
        val error: String?,
    ) : TimelineEvent
}

@Serializable
internal data class TimelineSnapshot(
    val version: Int = 1,
    @SerialName("collected_at") val collectedAt: String,
    @SerialName("window_ms") val windowMs: Long,
    @SerialName("screen_at_capture") val screenAtCapture: String?,
    val events: List<TimelineEvent>,
)

@Serializable
internal data class TimelineSnapshotBody(
    val taskId: String,
    val snapshot: TimelineSnapshot,
)

/**
 * Имена событий жизненного цикла. Общие для платформ: iOS даёт только «в фоне /
 * не в фоне», и если назвать их по-своему, инспектор получит два словаря вместо
 * одного и фильтр по `onResume` перестанет находить iOS-отчёты.
 */
internal object LifecycleEventNames {
    const val FOREGROUND = "onResume"
    const val BACKGROUND = "onPause"
}
