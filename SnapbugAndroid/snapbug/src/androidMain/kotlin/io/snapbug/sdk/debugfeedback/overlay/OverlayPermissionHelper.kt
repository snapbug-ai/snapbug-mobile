package io.snapbug.sdk.debugfeedback.overlay

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Utility for checking and requesting [Settings.ACTION_MANAGE_OVERLAY_PERMISSION]
 * (`SYSTEM_ALERT_WINDOW`).
 */
object OverlayPermissionHelper {

    /**
     * Returns `true` when the app already has permission to draw overlays.
     * Always returns `true` on API < 23 where the permission is granted at
     * install time.
     */
    fun canDrawOverlays(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }
    }

    /**
     * Opens the system settings screen where the user can grant overlay
     * permission for this app.
     */
    fun requestOverlayPermission(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
