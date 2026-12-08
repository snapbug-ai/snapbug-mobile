package io.snapbug.sdk

import android.util.Log
import android.widget.Toast

internal actual fun displayClearTextError(context: SnapbugContext) {
    Toast.makeText(
        /* context = */ context.context,
        /* text = */ "Cannot start Snapbug : ClearText Issue, see Logcat",
        /* duration = */ Toast.LENGTH_LONG
    )
        .show()
    Log.e(
        /* tag = */ "Snapbug",
        /* msg = */
        "Snapbug uses ClearText communication to the server, it seems you already have a network-security-config setup on your project, please ensure you allowed cleartext communication on your debug app https://github.com/snapbug-ai/snapbug-mobile?tab=readme-ov-file#-why-snapbug-cant-see-your-device-calls-and-how-to-fix-it-"
    )
}