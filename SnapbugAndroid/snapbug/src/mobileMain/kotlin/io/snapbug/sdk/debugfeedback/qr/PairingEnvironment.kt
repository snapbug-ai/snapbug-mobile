package io.snapbug.sdk.debugfeedback.qr

enum class PairingEnvironment(val relayHost: String) {
    Prod("license.snapbug.ai"),
    Dev("license-dev.snapbug.ai"),
    ;

    companion object {
        fun fromRelayHost(relayHost: String?): PairingEnvironment? = when (relayHost) {
            Prod.relayHost -> Prod
            Dev.relayHost -> Dev
            else -> null
        }

        fun fromQueryValue(value: String?): PairingEnvironment? = when (value?.lowercase()) {
            "prod" -> Prod
            "dev" -> Dev
            else -> null
        }
    }
}
