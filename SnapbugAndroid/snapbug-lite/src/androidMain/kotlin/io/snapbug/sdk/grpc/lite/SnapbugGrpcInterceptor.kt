package io.snapbug.sdk.grpc.lite

import io.grpc.CallOptions
import io.grpc.Channel
import io.grpc.ClientCall
import io.grpc.ClientInterceptor
import io.grpc.MethodDescriptor

// Copied from snapbug-all-no-op: :grpc:grpc-interceptor-lite is the real implementation
// that snapbug-all exposes via `api(project(":grpc:grpc-interceptor-lite"))`; there is no
// `-no-op` module for it, so the no-op twins (this one and snapbug-all-no-op's) hand-write
// a do-nothing interceptor under the SAME fully-qualified name instead of depending on the
// real module, so app code referencing it compiles unchanged in a release build.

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
