package io.snapbug.sdk.ktor

import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.request.HttpRequest
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.statement.HttpResponse

data class SnapbugNetworkIsImageParams(
    val request: HttpRequest,
    val response: HttpResponse,
    val responseContentType: String?,
)

class SnapbugKtorPluginConfig {
    var isImage: ((param: SnapbugNetworkIsImageParams) -> Boolean)? = null
    var shouldLog: ((request: HttpRequestBuilder) -> Boolean) = { true }
}

val SnapbugKtorPlugin = createClientPlugin("SnapbugKtorPlugin", ::SnapbugKtorPluginConfig) {
}

fun HttpClientConfig<*>.snapbugInterceptor() {
}