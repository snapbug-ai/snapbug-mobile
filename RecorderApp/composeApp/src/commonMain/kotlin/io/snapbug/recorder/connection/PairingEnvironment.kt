package io.snapbug.recorder.connection

enum class PairingEnvironment(val relayHost: String) {
    Prod("license.snapbug.ai"),
    Dev("license-dev.snapbug.ai"),
}
