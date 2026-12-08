package io.snapbug.sdk.reactnative

import android.app.Activity
import com.facebook.react.bridge.Arguments
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import com.facebook.react.bridge.ReadableMap
import com.facebook.react.modules.core.DeviceEventManagerModule
import io.snapbug.sdk.OverlayMode
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.bridge.SnapbugBridgeConnectionListener
import io.snapbug.sdk.bridge.SnapbugBridgeMessageListener
import io.snapbug.sdk.start

class SnapbugReactNativeModule(
    private val reactContext: ReactApplicationContext
) : ReactContextBaseJavaModule(reactContext) {

    override fun getName(): String = "SnapbugReactNative"

    private var listenerCount = 0
    private var listenersRegistered = false

    private val messageListener = SnapbugBridgeMessageListener { plugin, method, body ->
        val params = Arguments.createMap().apply {
            putString("type", "message")
            putString("plugin", plugin)
            putString("method", method)
            putString("body", body)
        }
        sendEvent("onSnapbugEvent", params)
    }

    private val connectionListener = SnapbugBridgeConnectionListener {
        val params = Arguments.createMap().apply {
            putString("type", "connected")
        }
        sendEvent("onSnapbugEvent", params)
    }

    /**
     * Boots the native SDK with every plugin installed, so a React Native app needs no Kotlin
     * of its own: `Snapbug.start()` in JS is the whole integration.
     *
     * Previously the module only bridged an SDK someone else had already started, and every
     * host app had to paste `Snapbug.start(this) { ... }` into its MainActivity. Getting it
     * wrong left the module silently inert, since every method here no-ops on a null instance.
     *
     * Resolves `false` when there is no Activity yet or the SDK is already running (a host
     * that still starts it itself keeps working, and a repeated call is harmless).
     */
    @ReactMethod
    fun start(options: ReadableMap?, promise: Promise) {
        val host: Activity? = reactContext.currentActivity
        if (host == null || isSdkInitialized()) {
            promise.resolve(false)
            return
        }

        val overlayMode = when (options?.optString("overlay")?.uppercase()) {
            "FAB" -> OverlayMode.FAB
            "NONE" -> OverlayMode.NONE
            else -> OverlayMode.BUBBLE
        }

        host.runOnUiThread {
            Snapbug.start(host) {
                overlay = overlayMode
                projectKey = options?.optString("projectKey")
                registerHomeScreenShortcut = options?.optBoolean("registerHomeScreenShortcut") ?: true
                crashReporter {
                    catchFatalErrors = options?.optBoolean("catchFatalErrors") ?: true
                }
                debugFeedback {
                    enabled = options?.optBoolean("enabled") ?: true
                    collectTimeline = options?.optBoolean("collectTimeline") ?: true
                    timelineMaxEvents = options?.optInt("timelineMaxEvents") ?: 200
                    timelineMaxAgeSeconds = options?.optInt("timelineMaxAgeSeconds") ?: 60
                    appVersion = options?.optString("appVersion")
                }
            }
            options?.optString("serverHost")?.let { Snapbug.instance?.updateServerHost(it) }

            // JS calls addListener before start, so registerBridgeListeners found no instance
            // to attach to. Now that there is one, attach.
            if (listenerCount > 0) registerBridgeListeners()
            promise.resolve(true)
        }
    }

    private fun isSdkInitialized(): Boolean = try {
        Snapbug.instance != null
    } catch (_: IllegalStateException) {
        false
    }

    private fun ReadableMap.optString(key: String): String? =
        if (hasKey(key) && !isNull(key)) getString(key) else null

    private fun ReadableMap.optBoolean(key: String): Boolean? =
        if (hasKey(key) && !isNull(key)) getBoolean(key) else null

    private fun ReadableMap.optInt(key: String): Int? =
        if (hasKey(key) && !isNull(key)) getInt(key) else null

    @ReactMethod
    fun sendMessage(plugin: String, method: String, body: String) {
        try {
            Snapbug.instance?.sendPluginMessage(plugin, method, body)
        } catch (_: IllegalStateException) {
            // Snapbug not initialized
        }
    }

    @ReactMethod
    fun updateServerHost(host: String) {
        try {
            Snapbug.instance?.updateServerHost(host)
        } catch (_: IllegalStateException) {
            // Snapbug not initialized
        }
    }

    @ReactMethod(isBlockingSynchronousMethod = true)
    fun getServerAddress(): String? {
        return try {
            Snapbug.instance?.serverAddress
        } catch (_: IllegalStateException) {
            null
        }
    }

    @ReactMethod(isBlockingSynchronousMethod = true)
    fun isInitialized(): Boolean {
        return try {
            Snapbug.instance != null
        } catch (_: IllegalStateException) {
            false
        }
    }

    @ReactMethod
    fun addListener(eventName: String) {
        if (listenerCount == 0) {
            registerBridgeListeners()
        }
        listenerCount++
    }

    @ReactMethod
    fun removeListeners(count: Int) {
        listenerCount -= count
        if (listenerCount <= 0) {
            listenerCount = 0
            unregisterBridgeListeners()
        }
    }

    private fun registerBridgeListeners() {
        // Both addListener and start() call this, in whichever order they happen — without the
        // flag the second one would register a duplicate and every event would arrive twice.
        if (listenersRegistered) return
        try {
            val snapbug = Snapbug.instance ?: return
            snapbug.addBridgeMessageListener(messageListener)
            snapbug.addBridgeConnectionListener(connectionListener)
            listenersRegistered = true
        } catch (_: IllegalStateException) {
            // Snapbug not initialized
        }
    }

    private fun unregisterBridgeListeners() {
        try {
            Snapbug.instance?.removeBridgeMessageListener(messageListener)
            Snapbug.instance?.removeBridgeConnectionListener(connectionListener)
        } catch (_: IllegalStateException) {
            // Snapbug not initialized
        }
        listenersRegistered = false
    }

    private fun sendEvent(eventName: String, params: com.facebook.react.bridge.WritableMap) {
        reactContext
            .getJSModule(DeviceEventManagerModule.RCTDeviceEventEmitter::class.java)
            .emit(eventName, params)
    }
}
