package io.snapbug.sdk.network.core.model

data class BadQualityConfig(
    val latency: LatencyConfig,
    val errorProbability: Double,
    val errors: List<Error>,
) {
    class LatencyConfig(
        val latencyTriggerProbability: Float,
        val minLatencyMs: Long,
        val maxLatencyMs: Long,
    ) {
        fun shouldSimulateLatency(): Boolean = false
        fun getRandomLatency(): Long = minLatencyMs
    }

    class Error(
        val weight: Float,
        val type: Type,
    ) {
        sealed interface Type {
            data class Body(
                val errorCode: Int,
                val errorBody: String,
                val errorContentType: String,
            ) : Type

            data class ErrorThrow(
                val classPath: String,
            ) : Type {
                fun generate(): Throwable? = null
            }
        }
    }

    fun shouldFail(): Boolean = false
    fun selectRandomError(): Error? = null
}
