package io.snapbug.sdk.debugfeedback.install

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.platform.ShareManager
import io.snapbug.sdk.debugfeedback.reports.freshShareTarget
import io.snapbug.sdk.plugins.debugfeedback.InstallApk
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/** Ход установки фикса без adb: загрузка APK с демона и системный установщик. */
internal sealed interface FixApkState {
    val runId: String

    data class Downloading(override val runId: String, val done: Long, val total: Long) : FixApkState {
        val percent: Int get() = if (total <= 0) 0 else (done * 100 / total).toInt()
    }

    /** APK проверен. [installerShown] — установщик уже открывали (сам, один раз). */
    data class Ready(override val runId: String, val file: File, val installerShown: Boolean = false) : FixApkState

    /** Приложению не разрешено ставить APK — пользователь в системных настройках. */
    data class NeedsPermission(override val runId: String, val file: File) : FixApkState

    data class Failed(override val runId: String, val message: String) : FixApkState
}

/**
 * Установка фикса без adb (`installProgress.mode = "apk"`): APK прогона качается кусками
 * ([FixApkDownloader]) в `cacheDir/snapbug_share/fix-<runId>.apk` — этот каталог отдаёт наружу
 * [io.snapbug.sdk.debugfeedback.platform.SnapbugShareFileProvider], — сверяется по sha256 и
 * открывается системным установщиком. Процессный объект: загрузка переживает поворот экрана и
 * выход из карточки; новый прогон или повторное нажатие отменяют прежнюю.
 */
internal object FixApkInstall {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<FixApkState?>(null)
    val state: StateFlow<FixApkState?> = _state.asStateFlow()
    private var job: Job? = null

    /** Начинает загрузку APK прогона [runId]; повторный вызов для того же прогона — no-op, пока он не упал. */
    @Synchronized
    fun download(context: Context, plugin: SnapbugDebugFeedbackPlugin, runId: String, apk: InstallApk) {
        val current = _state.value
        if (current != null && current.runId == runId && current !is FixApkState.Failed) return
        job?.cancel()
        _state.value = FixApkState.Downloading(runId, 0, apk.size)
        val dir = ShareManager.shareDir(context.applicationContext)
        job = scope.launch {
            val outcome = try {
                FixApkState.Ready(runId, fetch(plugin, runId, apk, dir))
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                SnapbugLogger.logError("DebugFeedback: fix APK download failed", t)
                FixApkState.Failed(runId, Strings.fixApkDownloadFailed(t.message.orEmpty()))
            }
            publish(outcome)
        }
    }

    /** Новый запрос установки: прежняя загрузка больше не нужна. */
    @Synchronized
    fun reset() {
        job?.cancel()
        job = null
        _state.value = null
    }

    /**
     * Открывает системный установщик для готового APK. Нет разрешения ставить приложения —
     * открывает его экран в настройках; после возврата карточка зовёт [onResumed].
     */
    fun openInstaller(context: Context) {
        val file = when (val s = _state.value) {
            is FixApkState.Ready -> s.file
            is FixApkState.NeedsPermission -> s.file
            else -> return
        }
        val runId = _state.value!!.runId
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                _state.value = FixApkState.NeedsPermission(runId, file)
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                return
            }
            _state.value = FixApkState.Ready(runId, file, installerShown = true)
            val uri = FileProvider.getUriForFile(context, ShareManager.authority(context), file)
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, APK_MIME)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (t: Throwable) {
            SnapbugLogger.logError("DebugFeedback: cannot open the package installer", t)
            _state.value = FixApkState.Failed(runId, Strings.fixApkInstallerFailed)
        }
    }

    /** Вернулись в карточку: если ждали разрешения и оно дано — сразу к установщику. */
    fun onResumed(context: Context) {
        if (_state.value !is FixApkState.NeedsPermission) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()) {
            openInstaller(context)
        }
    }

    private suspend fun fetch(plugin: SnapbugDebugFeedbackPlugin, runId: String, apk: InstallApk, dir: File): File {
        // Прежние копии каталога (старые APK, файлы «Поделиться») удаляются — как у любой новой копии.
        val (partPath, targetPath) = freshShareTarget(SystemFileSystem, Path(dir.absolutePath), "fix-${safeName(runId)}.apk")
        val part = File(partPath.toString())
        val target = File(targetPath.toString())
        try {
            downloadVerified(plugin.asFixApkChannel(), runId, apk, part) { done ->
                publish(FixApkState.Downloading(runId, done, apk.size))
            }
            if (!part.renameTo(target)) throw FixApkDownloadException("cannot save ${target.name}")
            return target
        } catch (t: Throwable) {
            part.delete()
            throw t
        }
    }

    // Поздний результат отменённой загрузки не должен затереть состояние нового прогона или сброс.
    private fun publish(next: FixApkState) {
        _state.update { current -> if (current?.runId == next.runId) next else current }
    }

    // runId приходит с демона; в имени файла — только безопасные символы.
    private fun safeName(runId: String): String = runId.replace(Regex("[^A-Za-z0-9_-]"), "_")

    private const val APK_MIME = "application/vnd.android.package-archive"
}

/** Качает APK прогона в [out] и сверяет sha256 с [apk]; расхождение — [FixApkDownloadException]. */
internal suspend fun downloadVerified(
    channel: FixApkChannel,
    runId: String,
    apk: InstallApk,
    out: File,
    onProgress: (Long) -> Unit = {},
) {
    val digest = MessageDigest.getInstance("SHA-256")
    FileOutputStream(out).use { stream ->
        FixApkDownloader(channel).download(
            runId = runId,
            size = apk.size,
            sink = { bytes ->
                stream.write(bytes)
                digest.update(bytes)
            },
            onProgress = onProgress,
        )
    }
    val actual = digest.digest().joinToString("") { "%02x".format(it) }
    if (!actual.equals(apk.sha256, ignoreCase = true)) throw FixApkDownloadException("sha256 mismatch")
}
