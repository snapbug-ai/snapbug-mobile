package io.snapbug.sdk.debugfeedback.platform

import androidx.core.content.FileProvider

/**
 * The SDK file provider for "Share". Its own class rather than `androidx.core.content.FileProvider`
 * directly: the host may have its own provider with the same `android:name`, and on manifest merge
 * two such nodes conflict. Authority — `${applicationId}.snapbug.fileprovider`
 * ([ShareManager.authority]); serves only `cacheDir/snapbug_share/`.
 */
class SnapbugShareFileProvider : FileProvider()
