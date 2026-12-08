package io.snapbug.sdk.okhttp

import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

data class SnapbugNetworkIsImageParams(
    val request: Request,
    val response: Response,
    val responseContentType: String?,
)

class SnapbugOkhttpInterceptor(
    private val isImage: ((SnapbugNetworkIsImageParams) -> Boolean)? = null,
    private val shouldLog: (chain: Interceptor.Chain) -> Boolean = { true },
) : Interceptor {

    @Throws(IOException::class)
    override fun intercept(chain: Interceptor.Chain): Response {
        return chain.proceed(chain.request())
    }
}