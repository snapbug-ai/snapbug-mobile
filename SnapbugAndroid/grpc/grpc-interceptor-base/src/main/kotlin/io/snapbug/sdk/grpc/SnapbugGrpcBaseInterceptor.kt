@file:OptIn(ExperimentalUuidApi::class)

package io.snapbug.sdk.grpc

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugLogger
import io.snapbug.sdk.grpc.model.RequestHolder
import io.snapbug.sdk.grpc.model.toHeaders
import io.snapbug.sdk.network.core.SnapbugNetworkPlugin
import io.snapbug.sdk.network.core.model.SnapbugNetworkRequest
import io.snapbug.sdk.network.core.model.SnapbugNetworkResponse
import io.snapbug.sdk.network.core.networkPlugin
import io.grpc.CallOptions
import io.grpc.Channel
import io.grpc.ClientCall
import io.grpc.ClientInterceptor
import io.grpc.ForwardingClientCall
import io.grpc.ForwardingClientCallListener
import io.grpc.Metadata
import io.grpc.MethodDescriptor
import io.grpc.Status
import kotlinx.coroutines.runBlocking
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

// Top-level rather than a lambda in the delegating constructor: under language 2.1 (the SDK's
// consumer floor) `Snapbug` there resolves through the not-yet-initialized instance.
private fun installedNetworkPlugin(): SnapbugNetworkPlugin? = runCatching { Snapbug.networkPlugin }.getOrNull()

abstract class SnapbugGrpcBaseInterceptor internal constructor(
    private val grpcFormatter: SnapbugGrpcBaseFormatter,
    private val networkPluginProvider: () -> SnapbugNetworkPlugin?,
) : ClientInterceptor {

    constructor(grpcFormatter: SnapbugGrpcBaseFormatter) : this(
        grpcFormatter = grpcFormatter,
        networkPluginProvider = ::installedNetworkPlugin,
    )

    private val snapbugGrpcPlugin = SnapbugGrpcPlugin()

    override fun <ReqT : Any?, RespT : Any?> interceptCall(
        method: MethodDescriptor<ReqT, RespT>,
        callOptions: CallOptions,
        next: Channel,
    ): ClientCall<ReqT, RespT> {
        val networkPlugin = networkPluginProvider()
        if (networkPlugin == null) {
            // do not intercept if no network plugin, just call
            return next.newCall(method, callOptions)
        }

        val callId = Uuid.random().toString()
        return LoggingForwardingClientCall(
            snapbugGrpcPlugin = snapbugGrpcPlugin,
            snapbugNetworkPlugin = networkPlugin,
            callId = callId,
            method = method,
            next = next,
            formatter = grpcFormatter,
            callOptions = callOptions,
        )
    }
}

private class LoggingForwardingClientCall<ReqT, RespT>(
    private val snapbugNetworkPlugin: SnapbugNetworkPlugin,
    private val snapbugGrpcPlugin: SnapbugGrpcPlugin,
    private val callId: String,
    private val method: MethodDescriptor<ReqT, RespT>,
    private val next: Channel,
    private val formatter: SnapbugGrpcBaseFormatter,
    callOptions: CallOptions,
) : ForwardingClientCall.SimpleForwardingClientCall<ReqT, RespT>(
    next.newCall(
        method,
        callOptions,
    ),
) {

    val requestHolder = RequestHolder()

    private var headers: Metadata? = null

    override fun start(responseListener: Listener<RespT>, headers: Metadata) {
        this.headers = headers
        super.start(
            LoggingClientCallListener(
                snapbugGrpcPlugin = snapbugGrpcPlugin,
                callId = callId,
                requestHolder = requestHolder,
                responseListener = responseListener,
                formatter = formatter,
            ),
            headers,
        )
    }

    // Set once the bad-network simulation has cancelled this call: the stubs still call
    // halfClose() right after sendMessage(), which throws "call was cancelled" on a real call.
    @Volatile
    private var failedBySnapbug = false

    override fun halfClose() {
        if (failedBySnapbug) return
        super.halfClose()
    }

    override fun sendMessage(message: ReqT) {
        if (failedBySnapbug) return
        val bodyString = formatter.format(message)
        val request = SnapbugNetworkRequest(
            url = next.authority(),
            method = method.fullMethodName,
            body = formatter.format(message),
            startTime = System.currentTimeMillis(),
            headers = headers?.toHeaders().orEmpty(),
            size = bodyString.toByteArray().size.toLong(), // not the real request size, but it gives a good idea
            isMocked = false, // cannot mock grpc
        )
        requestHolder.request.complete(request)
        snapbugGrpcPlugin.reportRequest(
            callId = callId,
            request = request
        )
        val failure = snapbugNetworkPlugin.badQualityConfig?.let { executeBadQuality(it) }
        if (failure != null) {
            // Ends the call with Status.CANCELLED + this cause; the listener logs it as the response.
            failedBySnapbug = true
            cancel("Snapbug: simulated network failure", failure)
            return
        }
        super.sendMessage(message)
    }
}

private class LoggingClientCallListener<RespT>(
    private val snapbugGrpcPlugin: SnapbugGrpcPlugin,
    private val callId: String,
    responseListener: ClientCall.Listener<RespT>,
    private val requestHolder: RequestHolder,
    private val formatter: SnapbugGrpcBaseFormatter,
) : ForwardingClientCallListener.SimpleForwardingClientCallListener<RespT>(
    responseListener,
) {

    private var headers: Metadata? = null
    private var message: RespT? = null

    override fun onClose(status: Status, trailers: Metadata) {
        try {
            runBlocking { requestHolder.request.await() }.let { request ->
                status.cause?.let { cause ->
                    snapbugGrpcPlugin.reportResponse(
                        callId = callId,
                        request = request,
                        response = SnapbugNetworkResponse(
                            body = null,
                            headers = emptyMap(),
                            httpCode = null,
                            contentType = "grpc",
                            size = null,
                            grpcStatus = null,
                            error = cause.message ?: cause.javaClass.simpleName,
                            requestHeaders = null,
                            isImage = false,
                        ),
                    )
                } ?: run {
                    val bodyString = formatter.format(message)
                    val size = bodyString.toByteArray().size.toLong()

                    snapbugGrpcPlugin.reportResponse(
                        callId = callId,
                        request = request,
                        response = SnapbugNetworkResponse(
                            body = bodyString,
                            headers = (this.headers ?: trailers).toHeaders(),
                            httpCode = null,
                            contentType = "grpc",
                            size = size, // not the real response size, but it gives a good idea
                            grpcStatus = status.code.toString(),
                            error = null,
                            requestHeaders = null,
                            isImage = false,
                        ),
                    )
                }
            }
        } catch (t: Throwable) {
            SnapbugLogger.logError("cannot find request for callId $callId", t)
        }
        super.onClose(status, trailers)
    }

    override fun onMessage(message: RespT) {
        super.onMessage(message)
        this.message = message
    }

    override fun onHeaders(headers: Metadata?) {
        super.onHeaders(headers)
        this.headers = headers
    }
}