package io.snapbug.recorder.platform

import io.snapbug.sdk.SnapbugContext

/** One string slot in the platform preferences (SharedPreferences / NSUserDefaults). */
interface ProjectCacheStore {
    fun read(): String?
    fun write(value: String)
}

expect fun platformProjectCacheStore(context: SnapbugContext): ProjectCacheStore
