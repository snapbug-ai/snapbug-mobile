package io.snapbug.sdk.error

import io.snapbug.sdk.dsl.SnapbugMarker

@SnapbugMarker
fun pluginNotInitialized(pluginName: String): Nothing = error("$pluginName is not initialized")
