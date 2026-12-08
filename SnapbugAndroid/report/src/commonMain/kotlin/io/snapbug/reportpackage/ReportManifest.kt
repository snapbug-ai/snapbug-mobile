package io.snapbug.reportpackage

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Содержимое `manifest.json`. Схема — спека, часть 1. */
@Serializable
data class ReportManifest(
    val formatVersion: Int = FORMAT_VERSION,
    val reportId: String,
    val createdAtMs: Long,
    val source: ReportSource,
    val app: AppInfo? = null,
    val screen: String? = null,
    val description: String = "",
    val annotations: List<ManifestAnnotation> = emptyList(),
    val keyPositionsMs: List<Long> = emptyList(),
    val consentCategories: List<String> = emptyList(),
    val web: WebInfo? = null,
    /**
     * Галочка «Автопилот» репортера в полном SDK: прогон «Починить» по этому репорту принимает план сам;
     * `false` — решения (вопросы, план, приёмка) приходят репортеру в приложение. `null` — не спрашивали
     * (lite, рекордер, расширение). Учитывается, только если в проекте включён автозапуск «Починить».
     */
    val autopilot: Boolean? = null,
    /** Заполняет [ReportPackageWriter]; значение, переданное писателю, игнорируется. */
    val files: List<ManifestFile> = emptyList(),
) {
    companion object {
        const val FORMAT_VERSION = 1
    }
}

@Serializable
enum class ReportSource {
    @SerialName("android_sdk") ANDROID_SDK,
    @SerialName("ios_sdk") IOS_SDK,
    @SerialName("recorder_app") RECORDER_APP,
    @SerialName("chrome_extension") CHROME_EXTENSION,
}

@Serializable
data class AppInfo(
    val packageName: String,
    val versionName: String? = null,
    val versionCode: String? = null,
)

/** Аннотация привязана к скриншоту по индексу: `screenshots/<screenshot>.jpg`. */
@Serializable
data class ManifestAnnotation(
    val screenshot: Int,
    val type: String,
    val id: String? = null,
    val label: String? = null,
    val text: String? = null,
    val color: String? = null,
    val geometry: ManifestGeometry? = null,
    /**
     * Индекс клипа голоса этой отметки — `voice/<voiceClip>.m4a` в пакете; `null` — отметка
     * без голоса. Вся речь клипа — голос отметки. Клипы, на которые не ссылается ни одна
     * отметка, — общий комментарий.
     */
    val voiceClip: Int? = null,
)

@Serializable
data class ManifestGeometry(
    val normalized: Boolean = true,
    val fromX: Float,
    val fromY: Float,
    val toX: Float,
    val toY: Float,
)

/** Только у `chrome_extension`. Поля — те же, что десктоп принимает в теле сообщения `startTask` старого протокола. */
@Serializable
data class WebInfo(
    val pageUrl: String? = null,
    val pageTitle: String? = null,
    val note: String? = null,
    val capturedAtMs: Long? = null,
    val viewportWidth: Int? = null,
    val viewportHeight: Int? = null,
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
)

@Serializable
data class ManifestFile(
    val path: String,
    val size: Long,
    /** sha256 содержимого, 64 символа в нижнем регистре. */
    val sha256: String,
)
