package io.snapbug.recorder

import androidx.compose.runtime.remember
import androidx.compose.ui.window.ComposeUIViewController
import io.snapbug.recorder.connection.RecorderSdkConnection
import io.snapbug.sdk.SnapbugContext

fun MainViewController() = ComposeUIViewController {
    // Mirror the Android wiring (MainActivity): own a single SDK adapter and thread
    // its connection state + connect/disconnect into the UI. The SDK isn't started
    // up front here (no Application on iOS) — RecorderSdkConnection.connectWithInfo
    // lazily starts it on the first manual connect, so pairing goes over the relay
    // (no WebRTC transport is installed in this shell).
    val sdkConnection = remember { RecorderSdkConnection(SnapbugContext()) }
    App(
        connectionState = sdkConnection.state,
        onConnect = { info -> sdkConnection.connectWithInfo(info) },
        onDisconnect = { sdkConnection.disconnect() },
    )
}
