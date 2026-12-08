package io.snapbug.sdk.network.core.datasource

import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.network.core.model.BadQualityConfig
import io.snapbug.sdk.network.core.model.MockNetworkResponse

internal actual inline fun buildSnapbugNetworkDataSource(context: SnapbugContext): SnapbugNetworkDataSource = SnapbugNetworkDataSourceWasmJs()

internal class SnapbugNetworkDataSourceWasmJs : SnapbugNetworkDataSource {
    override fun saveMocksToFile(mocks: List<MockNetworkResponse>) {}
    override fun loadMocksFromFile(): List<MockNetworkResponse> = emptyList()
    override fun saveBadNetworkConfig(config: BadQualityConfig?) {}
    override fun loadBadNetworkConfig(): BadQualityConfig? = null
}
