package io.snapbug.sdk.snapbug_flutter

import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import kotlin.test.Test
import org.mockito.Mockito

/*
 * Run with `./gradlew testDebugUnitTest` in `example/android/`, or from an IDE with JUnit
 * support.
 */

internal class SnapbugFlutterPluginTest {

  /**
   * `Snapbug.start()` in Dart is the whole integration, and it lands here. Starting the native
   * SDK needs an Activity to attach the overlay to; a plugin that has not been attached to one
   * yet must answer honestly rather than throw into the Dart future — the Dart side treats
   * `false` as "already running or not startable here" and keeps the bridge wired either way.
   */
  @Test
  fun start_withoutAnActivity_reportsThatItDidNotStart() {
    val plugin = SnapbugFlutterPlugin()

    val result: MethodChannel.Result = Mockito.mock(MethodChannel.Result::class.java)
    plugin.onMethodCall(MethodCall("start", emptyMap<String, Any>()), result)

    Mockito.verify(result).success(false)
  }

  /** Unknown methods stay unimplemented rather than being silently swallowed. */
  @Test
  fun unknownMethod_isReportedAsNotImplemented() {
    val plugin = SnapbugFlutterPlugin()

    val result: MethodChannel.Result = Mockito.mock(MethodChannel.Result::class.java)
    plugin.onMethodCall(MethodCall("getPlatformVersion", null), result)

    Mockito.verify(result).notImplemented()
  }
}
