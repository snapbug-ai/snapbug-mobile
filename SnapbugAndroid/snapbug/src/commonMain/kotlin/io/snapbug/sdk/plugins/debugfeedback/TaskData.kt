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
    /** Заголовок, который придумал AI по тексту и голосу отчёта; null — ещё нет или не придумывался. */
    val title: String? = null,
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
    /** AI-заголовок отчёта — как во «Входящих» десктопа. */
    val title: String? = null,
    /** Что сказано в голосовой заметке или видео — распознанный текст; null — речи нет или ещё распознаётся. */
    val transcript: String? = null,
    /** QA-заметки анализа. */
    val qaNotes: String? = null,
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
    /** `adb` — демон ставит сам; `apk` — телефон скачивает [apk] и ставит системным установщиком. */
    val mode: String? = null,
    val apk: InstallApk? = null,
) {
    /** Сборка готова, APK ждёт загрузки на телефон (режим без adb). */
    val apkReady: InstallApk? get() = apk.takeIf { mode == MODE_APK && status == "COMPLETED" }

    companion object {
        const val MODE_ADB = "adb"
        const val MODE_APK = "apk"
    }
}

/** APK фикса на демоне: размер и sha256 (hex) для проверки после загрузки. */
@Serializable
data class InstallApk(val size: Long, val sha256: String)

/** Кто просит установку: демон ищет по этим полям свой телефон среди `adb devices`. */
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

/** Кусок APK фикса от демона: [data] или [error]. */
class FixApkChunk(val runId: String, val offset: Long, val data: ByteArray?, val error: String?)
