package io.snapbug.sdk.grpc.lite

import io.grpc.CallOptions
import io.grpc.Channel
import io.grpc.ClientCall
import io.grpc.ClientInterceptor
import io.grpc.MethodDescriptor

class SnapbugGrpcFormatter(
    private val shouldExcludeField: (name: String) -> Boolean = defaultFieldExcluder,
) {
    fun <T> format(message: T): String =
        message.toString().takeIf { shouldExcludeField(it).not() }.orEmpty()

    companion object {
        val defaultFieldExcluder: (name: String) -> Boolean = { false }
    }
}

class SnapbugGrpcInterceptor(
    private val grpcFormatter: SnapbugGrpcFormatter = SnapbugGrpcFormatter(),
) : ClientInterceptor {
    override fun <ReqT : Any?, RespT : Any?> interceptCall(
        method: MethodDescriptor<ReqT, RespT>,
        callOptions: CallOptions,
        next: Channel,
    ): ClientCall<ReqT, RespT> = next.newCall(method, callOptions)
}
