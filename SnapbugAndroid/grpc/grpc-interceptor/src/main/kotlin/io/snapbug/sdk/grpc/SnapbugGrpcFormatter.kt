package io.snapbug.sdk.grpc

import com.google.protobuf.MessageOrBuilder
import com.google.protobuf.util.JsonFormat

class SnapbugGrpcFormatter : SnapbugGrpcBaseFormatter {

    private val printer = JsonFormat.printer().alwaysPrintFieldsWithNoPresence()

    override fun <T> format(message: T): String =
        (message as? MessageOrBuilder)?.let { printer.print(it) } ?: ""
}