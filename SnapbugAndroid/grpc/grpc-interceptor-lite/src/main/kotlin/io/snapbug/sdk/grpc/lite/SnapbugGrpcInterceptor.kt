package io.snapbug.sdk.grpc.lite

import io.snapbug.sdk.grpc.SnapbugGrpcBaseInterceptor

class SnapbugGrpcInterceptor(
    grpcFormatter : SnapbugGrpcFormatter = SnapbugGrpcFormatter()
) : SnapbugGrpcBaseInterceptor(
    grpcFormatter = grpcFormatter
)