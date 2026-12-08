package io.snapbug.sdk.apollo

import com.apollographql.apollo.ApolloClient
import com.apollographql.apollo.api.http.HttpRequest
import com.apollographql.apollo.api.http.HttpResponse
import com.apollographql.apollo.network.http.HttpInterceptor
import com.apollographql.apollo.network.http.HttpInterceptorChain

/**
 * No-op twin of the real interceptor: same public API, passes every call through and
 * captures nothing. Wired into release builds so that no report data leaves the app.
 */
class SnapbugApolloInterceptor(
    @Suppress("UNUSED_PARAMETER") shouldLog: (request: HttpRequest) -> Boolean = { true },
    @Suppress("UNUSED_PARAMETER") isImage: ((request: HttpRequest, response: HttpResponse) -> Boolean)? = null,
) : HttpInterceptor {

    override suspend fun intercept(
        request: HttpRequest,
        chain: HttpInterceptorChain,
    ): HttpResponse = chain.proceed(request)
}

/** No-op twin of the real helper: returns the builder unchanged. */
fun ApolloClient.Builder.snapbugInterceptor(): ApolloClient.Builder = this
