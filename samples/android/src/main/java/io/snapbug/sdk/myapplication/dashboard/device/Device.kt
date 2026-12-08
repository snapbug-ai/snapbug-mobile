package io.snapbug.sdk.myapplication.dashboard.device

import android.app.Activity
import android.os.Build
import android.util.DisplayMetrics
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update


data class Device(
    val name: String,
    val androidVersion: String,
    val language: String,
    val width: Int,
    val height: Int,
    val density: Float,
    val darkTheme: Boolean,
)

val deviceFlow = MutableStateFlow<Device?>(null)

fun initializeDeviceFlow(activity: Activity) {
    val configuration = activity.resources.configuration
    val language = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        configuration.locales[0]?.language
    } else {
        @Suppress("DEPRECATION")
        configuration.locale?.language
    } ?: Locale.getDefault().language

    val displayMetrics = DisplayMetrics()
    activity.windowManager.defaultDisplay.getMetrics(displayMetrics)

    deviceFlow.update {
        Device(
            name = "${Build.BRAND} ${Build.MODEL}",
            androidVersion = Build.VERSION.RELEASE,
            language = language,
            width = displayMetrics.widthPixels,
            height = displayMetrics.heightPixels,
            density = displayMetrics.density,
            darkTheme = true,
        )
    }
}
