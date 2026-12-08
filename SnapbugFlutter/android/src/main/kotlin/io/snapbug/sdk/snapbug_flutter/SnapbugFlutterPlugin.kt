package io.snapbug.sdk.snapbug_flutter

import android.app.Activity
import android.os.Handler
import android.os.Looper
import io.snapbug.sdk.OverlayMode
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.bridge.SnapbugBridgeConnectionListener
import io.snapbug.sdk.bridge.SnapbugBridgeMessageListener
import io.snapbug.sdk.start
import io.flutter.embedding.engine.plugins.FlutterPlugin
import io.flutter.embedding.engine.plugins.activity.ActivityAware
import io.flutter.embedding.engine.plugins.activity.ActivityPluginBinding
import io.flutter.plugin.common.EventChannel
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.MethodChannel.MethodCallHandler
import io.flutter.plugin.common.MethodChannel.Result

class SnapbugFlutterPlugin : FlutterPlugin, MethodCallHandler, ActivityAware {

    private lateinit var methodChannel: MethodChannel
    private lateinit var eventChannel: EventChannel
    private val mainHandler = Handler(Looper.getMainLooper())

    private var eventSink: EventChannel.EventSink? = null
    private var activity: Activity? = null
    private var listenersRegistered = false

    private val messageListener = SnapbugBridgeMessageListener { plugin, method, body ->
        mainHandler.post {
            eventSink?.success(
                mapOf(
                    "type" to "message",
                    "plugin" to plugin,
                    "method" to method,
                    "body" to body,
                )
            )
        }
    }

    private val connectionListener = SnapbugBridgeConnectionListener {
        mainHandler.post {
            eventSink?.success(mapOf("type" to "connected"))
        }
    }

    override fun onAttachedToEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        methodChannel = MethodChannel(binding.binaryMessenger, CHANNEL_NAME)
        methodChannel.setMethodCallHandler(this)

        eventChannel = EventChannel(binding.binaryMessenger, EVENT_CHANNEL_NAME)
        eventChannel.setStreamHandler(object : EventChannel.StreamHandler {
            override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
                eventSink = events
                registerBridgeListeners()
            }

            override fun onCancel(arguments: Any?) {
                unregisterBridgeListeners()
                eventSink = null
            }
        })
    }

    override fun onMethodCall(call: MethodCall, result: Result) {
        when (call.method) {
            "start" -> result.success(startNativeSdk(call))

            "sendMessage" -> {
                val plugin = call.argument<String>("plugin")
                val method = call.argument<String>("method")
                val body = call.argument<String>("body")
                if (plugin != null && method != null && body != null) {
                    Snapbug.instance?.sendPluginMessage(plugin, method, body)
                    result.success(null)
                } else {
                    result.error("INVALID_ARGS", "plugin, method, and body are required", null)
                }
            }

            "updateServerHost" -> {
                val host = call.argument<String>("host")
                if (host != null) {
                    Snapbug.instance?.updateServerHost(host)
                    result.success(null)
                } else {
                    result.error("INVALID_ARGS", "host is required", null)
                }
            }

            "getServerAddress" -> {
                result.success(Snapbug.instance?.serverAddress)
            }

            "isInitialized" -> {
                result.success(
                    try {
                        Snapbug.instance != null
                    } catch (_: IllegalStateException) {
                        false
                    }
                )
            }

            else -> result.notImplemented()
        }
    }

    override fun onDetachedFromEngine(binding: FlutterPlugin.FlutterPluginBinding) {
        methodChannel.setMethodCallHandler(null)
        unregisterBridgeListeners()
        eventSink = null
    }

    // ActivityAware — Snapbug.start needs an Activity for the overlay, and a Flutter app has
    // no Application-class hook the plugin could use instead.

    override fun onAttachedToActivity(binding: ActivityPluginBinding) {
        activity = binding.activity
    }

    override fun onReattachedToActivityForConfigChanges(binding: ActivityPluginBinding) {
        activity = binding.activity
    }

    override fun onDetachedFromActivityForConfigChanges() {
        activity = null
    }

    override fun onDetachedFromActivity() {
        activity = null
    }

    /**
     * Boots the native SDK with every plugin installed, so a Flutter app needs no Kotlin of
     * its own: `Snapbug.start()` in Dart is the whole integration.
     *
     * Previously the plugin only bridged an SDK someone else had already started, and every
     * host app had to paste `Snapbug.start(this) { ... }` into its MainActivity. Getting it
     * wrong left the plugin silently inert, since every method here no-ops on a null instance.
     *
     * Returns `false` when there is no Activity yet or the SDK is already running (a host that
     * still starts it itself keeps working, and a repeated `Snapbug.start()` is harmless).
     */
    private fun startNativeSdk(call: MethodCall): Boolean {
        val host = activity ?: return false
        if (isSdkInitialized()) return false

        val overlayMode = when (call.argument<String>("overlay")?.uppercase()) {
            "FAB" -> OverlayMode.FAB
            "NONE" -> OverlayMode.NONE
            else -> OverlayMode.BUBBLE
        }
        val enabled = call.argument<Boolean>("enabled") ?: true

        Snapbug.start(host) {
            overlay = overlayMode
            projectKey = call.argument<String>("projectKey")
            registerHomeScreenShortcut = call.argument<Boolean>("registerHomeScreenShortcut") ?: true
            crashReporter {
                catchFatalErrors = call.argument<Boolean>("catchFatalErrors") ?: true
            }
            debugFeedback {
                this.enabled = enabled
                collectTimeline = call.argument<Boolean>("collectTimeline") ?: true
                timelineMaxEvents = call.argument<Int>("timelineMaxEvents") ?: 200
                timelineMaxAgeSeconds = call.argument<Int>("timelineMaxAgeSeconds") ?: 60
                appVersion = call.argument<String>("appVersion")
            }
        }
        call.argument<String>("serverHost")?.let { Snapbug.instance?.updateServerHost(it) }

        // The event channel is usually listening before the SDK exists, so onListen found no
        // instance to attach to. Now that there is one, attach.
        registerBridgeListeners()
        return true
    }

    private fun isSdkInitialized(): Boolean = try {
        Snapbug.instance != null
    } catch (_: IllegalStateException) {
        false
    }

    private fun registerBridgeListeners() {
        // Both onListen and startNativeSdk call this, in whichever order they happen — without
        // the flag the second one would register a duplicate and every event would arrive twice.
        if (listenersRegistered) return
        try {
            val snapbug = Snapbug.instance ?: return
            snapbug.addBridgeMessageListener(messageListener)
            snapbug.addBridgeConnectionListener(connectionListener)
            listenersRegistered = true
        } catch (_: IllegalStateException) {
            // Snapbug not initialized yet — listeners will be added when Dart side retries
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

    companion object {
        private const val CHANNEL_NAME = "io.snapbug.sdk/snapbug"
        private const val EVENT_CHANNEL_NAME = "io.snapbug.sdk/snapbug_events"
    }
}
