package io.snapbug.reportpackage

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Contents of `manifest.json`. */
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
     * The reporter's "Autopilot" choice in the full SDK: `true` lets an automatic fix run for this
     * report accept its plan on its own; `false` sends decisions (questions, plan, acceptance) to
     * the reporter in the app. `null` means not asked (lite, recorder, extension).
     */
    val autopilot: Boolean? = null,
    /**
     * [ReportType.wire] chosen by the reporter, `null` = "Auto". A string, not the enum, so an unknown
     * value from a newer SDK doesn't break parsing. Omitted from JSON when null: older desktops reject
     * unknown keys, and "Auto" must keep working with them.
     */
    val reportType: String? = null,
    /**
     * Id of the desktop project the reporter picked for this report (from the list that desktop
     * sent), `null` = not chosen, the desktop decides. Omitted from JSON when null: older desktops
     * reject unknown keys, so a report without a choice keeps working with them; a non-null value
     * only ever comes from a list a newer desktop sent.
     */
    val projectId: String? = null,
    /**
     * [ReportRunMode.wire] chosen by the reporter for this report, `null` = full run with a plan.
     * Omitted from JSON when null: older desktops reject unknown keys.
     */
    val runMode: String? = null,
    /**
     * [ReportVerify.wire] chosen by the reporter for this report, `null` = the desktop decides
     * (on a device when it can). Omitted from JSON when null, like [runMode].
     */
    val verify: String? = null,
    /** Filled in by [ReportPackageWriter]; any value passed to the writer is ignored. */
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

/** An annotation is bound to a screenshot by index: `screenshots/<screenshot>.jpg`. */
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
     * Index of this mark's voice clip, `voice/<voiceClip>.m4a` in the package; `null` means no
     * voice. Clips that no mark refers to are a general comment.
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

/** Only for `chrome_extension`. */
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
    /** Content sha256, 64 lowercase hex characters. */
    val sha256: String,
)
