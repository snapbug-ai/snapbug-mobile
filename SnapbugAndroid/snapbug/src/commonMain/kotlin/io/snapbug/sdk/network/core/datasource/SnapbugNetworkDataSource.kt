package io.snapbug.sdk.network.core.datasource

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.network.core.model.BadQualityConfig
import io.snapbug.sdk.network.core.model.MockNetworkResponse

internal interface SnapbugNetworkDataSource {
    fun saveMocksToFile(mocks: List<MockNetworkResponse>)
    fun loadMocksFromFile(): List<MockNetworkResponse>
    fun saveBadNetworkConfig(config: BadQualityConfig?)
    fun loadBadNetworkConfig(): BadQualityConfig?
}

internal expect inline fun buildSnapbugNetworkDataSource(
    context: SnapbugContext
): SnapbugNetworkDataSource