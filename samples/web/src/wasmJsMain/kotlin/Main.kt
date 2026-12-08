import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.SnapbugContext
import io.snapbug.sdk.plugins.analytics.SnapbugAnalytics
import io.snapbug.sdk.plugins.analytics.analytics
import io.snapbug.sdk.plugins.analytics.model.AnalyticsEvent
import io.snapbug.sdk.plugins.analytics.model.analyticsProperty
import io.snapbug.sdk.plugins.logs.SnapbugLogs
import io.snapbug.sdk.startSnapbug
import kotlinx.browser.document
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.w3c.dom.HTMLInputElement
import kotlin.random.Random

private fun consoleWarn(message: String): Unit = js("console.warn(message)")
private fun consoleError(message: String): Unit = js("console.error(message)")

fun main() {
    startSnapbug(SnapbugContext()) {
        install(SnapbugAnalytics)
        install(SnapbugLogs)
    }

    wireConnectForm()
    observeConnectionState()

    document.getElementById("print-logs")?.addEventListener("click", {
        val value = Random.nextInt(1000)
        println("stdout test log #$value from sample-web")
        consoleWarn("console.warn test log #$value from sample-web")
        consoleError("console.error test log #$value from sample-web")
    })

    document.getElementById("send-analytics")?.addEventListener("click", {
        Snapbug.analytics("firebase").logEvents(
            AnalyticsEvent(
                "clicked user",
                "userId" analyticsProperty "1024",
                "username" analyticsProperty "florent",
            ),
            AnalyticsEvent(
                "opened profile",
                "userId" analyticsProperty "2048",
                "username" analyticsProperty "kevin",
            ),
        )
        println("Analytics events sent")
    })

    println("sample-web started — Snapbug SDK initialized")
}

/**
 * Manual pairing, the browser's stand-in for scanning the inspector's QR code.
 * `updateRelay` also persists the pairing, so the next page load reconnects on
 * its own without retyping the code.
 */
private fun wireConnectForm() {
    val relayInput = document.getElementById("relay-host") as? HTMLInputElement
    val roomInput = document.getElementById("room-code") as? HTMLInputElement

    document.getElementById("connect")?.addEventListener("click", {
        val relayHost = relayInput?.value?.trim().orEmpty()
        val roomCode = roomInput?.value?.trim().orEmpty()
        if (relayHost.isEmpty() || roomCode.isEmpty()) {
            setStatus("укажите relay host и код комнаты")
            return@addEventListener
        }
        setStatus("подключаемся к $roomCode…")
        Snapbug.instance?.updateRelay(relayHost = relayHost, roomCode = roomCode)
    })
}

private fun observeConnectionState() {
    val snapbug = Snapbug.instance ?: return
    CoroutineScope(Dispatchers.Main).launch {
        snapbug.connectionState.collect { state ->
            setStatus(
                when (state) {
                    is SnapbugConnectionState.Connected ->
                        if (state.viaRelay) "подключено (relay)" else "подключено"
                    SnapbugConnectionState.Connecting -> "подключаемся…"
                    SnapbugConnectionState.Disconnected -> "не подключено"
                    is SnapbugConnectionState.Error -> "ошибка: ${state.message}"
                }
            )
        }
    }
}

private fun setStatus(text: String) {
    document.getElementById("status")?.textContent = text
}
