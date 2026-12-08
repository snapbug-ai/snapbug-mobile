package io.snapbug.sdk.grpc

import io.grpc.ManagedChannel
import io.grpc.MethodDescriptor
import io.grpc.Server
import io.grpc.ServerServiceDefinition
import io.grpc.Status
import io.grpc.StatusRuntimeException
import io.grpc.inprocess.InProcessChannelBuilder
import io.grpc.inprocess.InProcessServerBuilder
import io.grpc.stub.ClientCalls
import io.grpc.stub.ServerCalls
import io.snapbug.sdk.network.core.SnapbugNetworkPlugin
import io.snapbug.sdk.network.core.model.BadQualityConfig
import io.snapbug.sdk.network.core.model.MockNetworkResponse
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkCallResponse
import io.snapbug.sdk.network.core.model.SnapbugWebSocketEvent
import io.snapbug.sdk.network.core.model.SnapbugWebSocketMockListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.ConnectException
import java.util.concurrent.atomic.AtomicInteger

class GrpcBadQualityTest {

    private val serverName = InProcessServerBuilder.generateName()
    private val handled = AtomicInteger()
    private val server: Server = InProcessServerBuilder.forName(serverName)
        .directExecutor()
        .addService(
            ServerServiceDefinition.builder("test.Echo")
                .addMethod(
                    ECHO,
                    ServerCalls.asyncUnaryCall { request: String, observer ->
                        handled.incrementAndGet()
                        observer.onNext("echo:$request")
                        observer.onCompleted()
                    },
                )
                .build(),
        )
        .build()
        .start()

    private var channel: ManagedChannel? = null

    @After
    fun tearDown() {
        channel?.shutdownNow()
        server.shutdownNow()
    }

    private fun call(badQuality: BadQualityConfig?): String {
        val interceptor = object : SnapbugGrpcBaseInterceptor(
            grpcFormatter = object : SnapbugGrpcBaseFormatter {
                override fun <T> format(message: T): String = message.toString()
            },
            networkPluginProvider = { FakeNetworkPlugin(badQuality) },
        ) {}
        val channel = InProcessChannelBuilder.forName(serverName)
            .directExecutor()
            .intercept(interceptor)
            .build()
            .also { channel = it }
        return ClientCalls.blockingUnaryCall(channel, ECHO, io.grpc.CallOptions.DEFAULT, "hi")
    }

    @Test
    fun withoutBadQualityTheCallGoesThrough() {
        assertEquals("echo:hi", call(badQuality = null))
        assertEquals(1, handled.get())
    }

    @Test
    fun simulatedFailureFailsTheCallWithItsCauseAndNeverReachesTheServer() {
        val error = try {
            call(alwaysFail(ConnectException::class.java.name))
            throw AssertionError("call should have failed")
        } catch (e: StatusRuntimeException) {
            e
        }
        // Not IllegalStateException("call was cancelled") from the stub's halfClose().
        assertEquals(Status.Code.CANCELLED, error.status.code)
        assertTrue(error.status.cause is ConnectException)
        assertEquals(0, handled.get())
    }

    private fun alwaysFail(classPath: String) = BadQualityConfig(
        latency = BadQualityConfig.LatencyConfig(
            latencyTriggerProbability = 0f,
            minLatencyMs = 0,
            maxLatencyMs = 0,
        ),
        errorProbability = 1.0,
        errors = listOf(
            BadQualityConfig.Error(
                weight = 1f,
                type = BadQualityConfig.Error.Type.ErrorThrow(classPath = classPath),
            ),
        ),
    )

    private class FakeNetworkPlugin(
        override val badQualityConfig: BadQualityConfig?,
    ) : SnapbugNetworkPlugin {
        override val key: String = "network"
        override val mocks: Collection<MockNetworkResponse> = emptyList()
        override val captureImageBytes: Boolean = false
        override val maxImageBytesSize: Long = 0
        override fun logRequest(request: SnapbugNetworkCallRequest) = Unit
        override fun logResponse(response: SnapbugNetworkCallResponse) = Unit
        override fun snapshot(): String = "[]"
        override suspend fun logWebSocket(event: SnapbugWebSocketEvent) = Unit
        override suspend fun registerWebSocketMockListener(id: String, listener: SnapbugWebSocketMockListener) = Unit
        override suspend fun onMessageReceived(method: String, body: String) = Unit
        override suspend fun onConnectedToServer() = Unit
    }

    private companion object {
        val STRING_MARSHALLER = object : MethodDescriptor.Marshaller<String> {
            override fun stream(value: String): InputStream = ByteArrayInputStream(value.toByteArray())
            override fun parse(stream: InputStream): String = stream.readBytes().decodeToString()
        }

        val ECHO: MethodDescriptor<String, String> = MethodDescriptor.newBuilder<String, String>()
            .setType(MethodDescriptor.MethodType.UNARY)
            .setFullMethodName("test.Echo/Echo")
            .setRequestMarshaller(STRING_MARSHALLER)
            .setResponseMarshaller(STRING_MARSHALLER)
            .build()
    }
}
