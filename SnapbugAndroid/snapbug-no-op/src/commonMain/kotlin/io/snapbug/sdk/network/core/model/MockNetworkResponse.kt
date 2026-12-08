package io.snapbug.sdk.network.core.model

data class MockNetworkResponse(
    val expectation: Expectation,
    val response: Response,
) {
    data class Expectation(
        val urlPattern: String,
        val method: String,
    ) {
        fun matches(url: String, method: String): Boolean = false
    }

    sealed interface Response {
        val delay: Long

        data class Body(
            val httpCode: Int,
            val body: String,
            override val delay: Long,
            val mediaType: String,
            val headers: Map<String, String>,
        ) : Response

        data class ErrorThrow(
            val classPath: String,
            override val delay: Long,
        ) : Response {
            fun generate(): Throwable? = null
        }
    }
}
