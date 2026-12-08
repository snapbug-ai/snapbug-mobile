package io.snapbug.sdk.myapplication.grpc

import io.snapbug.sdk.grpc.lite.SnapbugGrpcInterceptor
import io.grpc.CallOptions
import io.grpc.ManagedChannel
import io.grpc.ManagedChannelBuilder
// TODO: Re-enable when protobuf-gradle-plugin supports AGP 9
// import io.grpc.examples.helloworld.GreeterGrpcKt
// import io.grpc.examples.helloworld.helloRequest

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

    // TODO: Re-enable when protobuf-gradle-plugin supports AGP 9
    // val greeterClient by lazy {
    //     GreeterGrpcKt.GreeterCoroutineStub(
    //         channel = channel,
    //         callOptions = CallOptions.DEFAULT,
    //     )
    // }

    suspend fun sayHello() : String? {
        // TODO: Re-enable when protobuf-gradle-plugin supports AGP 9
        return null
        // try {
        //     val request = helloRequest {
        //         name = "florent"
        //     }
        //     val response = greeterClient.sayHello(request)
        //     return response.message
        // } catch (t: Throwable) {
        //     t.printStackTrace()
        //     return null
        // }
    }
}
