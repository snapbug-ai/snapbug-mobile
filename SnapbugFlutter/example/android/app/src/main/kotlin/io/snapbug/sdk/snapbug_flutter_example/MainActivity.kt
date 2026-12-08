package io.snapbug.sdk.snapbug_flutter_example

import android.os.Bundle
import io.flutter.embedding.android.FlutterActivity
import io.snapbug.sdk.OverlayMode
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.start

class MainActivity : FlutterActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Optional. `Snapbug.start()` in Dart already boots the SDK through the plugin —
        // the RN example shows that zero-Kotlin path. This one starts it natively instead,
        // because declaring the app's own deeplinks has no Dart equivalent; the plugin sees
        // a running SDK and only wires the bridge. Snapbug.start takes an Activity (it needs
        // one to attach the overlay to), which is why this lives here and not in Application.
        Snapbug.start(this) {
            overlay = OverlayMode.BUBBLE
            crashReporter { catchFatalErrors = true }
            deeplinks {
                deeplink("snapbug://product", label = "Open product") {
                    param("id", autoComplete = (1..8).map { it.toString() })
                }
            }
            debugFeedback {
                screenNameProvider = { "Flutter" }
                appVersion = "1.0.0"
            }
        }
    }
}
