package io.snapbug.sdk.grpc.model

import io.snapbug.sdk.network.core.model.SnapbugNetworkRequest
import kotlinx.coroutines.CompletableDeferred

internal data class RequestHolder(
    val request: CompletableDeferred<SnapbugNetworkRequest> = CompletableDeferred()
)