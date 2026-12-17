package io.snapbug.recorder.platform

import io.snapbug.sdk.SnapbugContext
import platform.Foundation.NSUserDefaults

private const val KEY_PROJECTS = "recorder_desktop_projects"

actual fun platformProjectCacheStore(context: SnapbugContext): ProjectCacheStore {
    val defaults = NSUserDefaults.standardUserDefaults
    return object : ProjectCacheStore {
        override fun read(): String? = defaults.stringForKey(KEY_PROJECTS)
        override fun write(value: String) {
            defaults.setObject(value, KEY_PROJECTS)
        }
    }
}
