package io.snapbug.sdk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

internal class SnapbugBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        SnapbugLogger.log("Started detection broadcast receiver with: ${intent?.action}")

        val serial = intent?.getStringExtra("serial")
        if (serial != null) {
            SnapbugLogger.log("serial : $serial")

            //Snapbug.client?.devicePlugin?.registerWithSerial(serial)
        }
    }
}