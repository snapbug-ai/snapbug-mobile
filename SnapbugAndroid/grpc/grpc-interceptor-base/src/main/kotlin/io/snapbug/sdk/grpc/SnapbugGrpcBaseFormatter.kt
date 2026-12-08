package io.snapbug.sdk.grpc

interface SnapbugGrpcBaseFormatter {

    fun <T> format(message: T): String
}