package io.snapbug.sdk.network.core.datasource

import io.snapbug.sdk.SnapbugContext

internal actual inline fun buildSnapbugNetworkDataSource(
    context: SnapbugContext
): SnapbugNetworkDataSource = SnapbugNetworkDataSourceAndroid(context = context.context)