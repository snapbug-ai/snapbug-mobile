package io.snapbug.sdk.grpc

class SnapbugGrpcInterceptor(
    grpcFormatter: SnapbugGrpcBaseFormatter = SnapbugGrpcFormatter()
) : SnapbugGrpcBaseInterceptor(
    grpcFormatter = grpcFormatter,
)