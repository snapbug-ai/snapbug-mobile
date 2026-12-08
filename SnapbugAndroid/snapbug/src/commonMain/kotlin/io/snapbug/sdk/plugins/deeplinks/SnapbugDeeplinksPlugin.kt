package io.snapbug.sdk.plugins.deeplinks

import io.snapbug.sdk.SnapbugPlugin
import io.snapbug.sdk.plugins.deeplinks.model.DeeplinkModel

interface SnapbugDeeplinksPlugin : SnapbugPlugin {
    suspend fun registerDeeplinks(deeplinks: List<DeeplinkModel>)
}
