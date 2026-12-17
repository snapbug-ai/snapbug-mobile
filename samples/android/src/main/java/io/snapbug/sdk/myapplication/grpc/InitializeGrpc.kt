package io.snapbug.sdk.myapplication.grpc

import io.snapbug.sdk.grpc.lite.SnapbugGrpcInterceptor
import io.grpc.CallOptions
import io.grpc.ManagedChannel
import io.grpc.ManagedChannelBuilder

object GrpcController {
    val channel: ManagedChannel by lazy {
        ManagedChannelBuilder
            .forAddress("localhost", 50051)
            .usePlaintext()
            .intercept(
                SnapbugGrpcInterceptor()
            )
            .build()
    }

    suspend fun sayHello() : String? {
        // The generated Greeter stub is disabled until protobuf-gradle-plugin supports AGP 9.
        return null
    }
}
