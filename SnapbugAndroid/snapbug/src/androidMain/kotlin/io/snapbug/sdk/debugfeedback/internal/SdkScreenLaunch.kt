package io.snapbug.sdk.debugfeedback.internal

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent

/**
 * Opens an SDK screen (Tasks, Ask AI, Connect...).
 *
 * From an Activity, without `NEW_TASK`: the screen goes into the caller's task on top of it, and
 * Back returns to where it was opened from. This matters for the report sheet (SNA-268): it has
 * its own task (`taskAffinity=""`), and with `NEW_TASK` the link went into the host's task while
 * the sheet stayed alive in a hidden task; the next bubble tap brought it back with an old
 * screenshot. From a service/application context there is no Activity, so `NEW_TASK` as before.
 */
internal fun Context.startSdkScreen(intent: Intent) {
    val activity = findActivity()
    if (activity != null) {
        activity.startActivity(intent)
    } else {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** The Activity behind [Context] (Compose `LocalContext` may be a wrapper). */
internal fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.findActivity()
    else -> null
}
