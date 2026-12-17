package io.snapbug.sdk.plugins.debugfeedback

import kotlinx.serialization.Serializable

@Serializable
data class TaskSummary(
    val id: String,
    val status: String,
    val description: String = "",
    val createdAtMs: Long = 0,
    val pageUrl: String? = null,
    val flowStatus: String? = null,
    /** Title the AI came up with from the report's text and voice; null — not yet or never generated. */
    val title: String? = null,
    /** Project the report is attributed to on the desktop; null = not determined. */
    val projectId: String? = null,
    val projectName: String? = null,
)

@Serializable
internal data class TaskListBody(val tasks: List<TaskSummary> = emptyList())

@Serializable
internal data class TaskStatusUpdateBody(val taskId: String, val status: String)

@Serializable
data class TaskDetail(
    val taskId: String,
    val status: String,
    val description: String = "",
    val stepsToReproduce: String = "",
    val diffSummary: String = "",
    val log: String = "",
    val availableImageKinds: List<String> = emptyList(),
    val flowStatus: String? = null,
    /** The report's AI title — as in the desktop "Inbox". */
    val title: String? = null,
    /** What was said in the voice note or video — the transcribed text; null — no speech or still transcribing. */
    val transcript: String? = null,
    val qaNotes: String? = null,
    /** Project the report is attributed to on the desktop; null = not determined. */
    val projectId: String? = null,
    val projectName: String? = null,
)

@Serializable
internal data class TaskDetailRequestBody(val taskId: String)

@Serializable
internal data class TaskImageRequestBody(val taskId: String, val kind: String)

@Serializable
internal data class TaskImageResponseBody(
    val taskId: String,
    val kind: String,
    val base64: String? = null,
)

@Serializable
data class InstallRunStep(val label: String, val command: String, val status: String)

@Serializable
data class InstallRun(
    val runId: String,
    val status: String,                 // RUNNING | COMPLETED | FAILED
    val steps: List<InstallRunStep> = emptyList(),
    val log: String = "",
    val error: String? = null,
    /** `adb` — the desktop installs it itself; `apk` — the phone downloads [apk] and installs it with the system installer. */
    val mode: String? = null,
    val apk: InstallApk? = null,
) {
    /** The build is ready, the APK awaits download to the phone (no-adb mode). */
    val apkReady: InstallApk? get() = apk.takeIf { mode == MODE_APK && status == "COMPLETED" }

    companion object {
        const val MODE_ADB = "adb"
        const val MODE_APK = "apk"
    }
}

/** The fix APK on the desktop: size and sha256 (hex) for verification after download. */
@Serializable
data class InstallApk(val size: Long, val sha256: String)

/** Who requests the install: the desktop uses these fields to find this phone among `adb devices`. */
@Serializable
internal data class InstallDevice(val model: String, val manufacturer: String, val fingerprint: String)

@Serializable
internal data class InstallTaskRequestBody(val taskId: String, val device: InstallDevice? = null)

@Serializable
internal data class FixApkReadBody(val runId: String, val offset: Long, val length: Int)

@Serializable
internal data class FixApkDataBody(
    val runId: String,
    val offset: Long,
    val data: String? = null,
    val error: String? = null,
)

/** A chunk of the fix APK from the desktop: [data] or [error]. */
class FixApkChunk(val runId: String, val offset: Long, val data: ByteArray?, val error: String?)
