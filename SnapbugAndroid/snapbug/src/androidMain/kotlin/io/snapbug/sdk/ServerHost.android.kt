package io.snapbug.sdk

import io.snapbug.sdk.utils.NetUtils

internal actual fun getServerHost(snapbugContext: SnapbugContext): String {
    val appContext = snapbugContext.context
    return NetUtils.getServerHost(context = appContext)
}