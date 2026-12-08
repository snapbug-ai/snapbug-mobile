@file:OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.lite

import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.invoke
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSDate
import platform.Foundation.NSStringFromClass
import platform.Foundation.timeIntervalSince1970
import platform.UIKit.UIApplication
import platform.UIKit.UIEventSubtypeMotionShake
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UINavigationController
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UITabBarController
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.objc.class_addMethod
import platform.objc.class_getInstanceMethod
import platform.objc.method_getImplementation
import platform.objc.method_getTypeEncoding
import platform.objc.method_setImplementation
import platform.objc.object_getClass
import platform.objc.sel_registerName
import kotlin.math.min

/**
 * What iOS lite puts on screen around [SnapbugLiteIos]: the shake hook, the screenshot and
 * the report sheet ([liteReportSheet]). Plain UIKit, no Compose — a release app
 * should not carry a second UI toolkit for one sheet. Main thread only.
 */
internal object LiteIosReporter {

    private var enabled = false
    private var shakeEnabled = false
    private var screenNameProvider: (() -> String?)? = null
    private var lastShakeSeconds = 0.0
    private var presented: UIViewController? = null

    fun configure(enabled: Boolean, shake: Boolean, screenNameProvider: (() -> String?)?) {
        this.enabled = enabled
        shakeEnabled = shake
        this.screenNameProvider = screenNameProvider
        if (shake) ShakeHook.install()
    }

    fun onShake() {
        if (!shakeEnabled) return
        // One shake is several motion events; 2 s like Android's LiteController debounce.
        val now = NSDate().timeIntervalSince1970
        if (now - lastShakeSeconds < 2) return
        lastShakeSeconds = now
        report()
    }

    /** Screenshot of the key window, then the report sheet over it. Ignored while a report is
     *  already open, or before lite has started. */
    fun report() {
        if (!enabled || !SnapbugLiteIos.isStarted) return
        if (presented?.presentingViewController != null) return
        val window = keyWindow() ?: return
        val top = topController(window.rootViewController) ?: return
        val format = UIGraphicsImageRendererFormat().apply { scale = min(window.screen.scale, 2.0) }
        val size = window.bounds.useContents { CGSizeMake(size.width, size.height) }
        // afterScreenUpdates = true: Compose Multiplatform draws into a Metal layer, which a
        // snapshot of the last committed frame leaves blank.
        val shot = UIGraphicsImageRenderer(size = size, format = format).imageWithActions { _ ->
            window.drawViewHierarchyInRect(window.bounds, afterScreenUpdates = true)
        }
        val sheet = liteReportSheet(shot, screenName(top))
        presented = sheet
        top.presentViewController(sheet, animated = true, completion = null)
    }

    /** The app's own name for the screen if it gave one, else the visible controller inside
     *  navigation / tab containers. */
    private fun screenName(top: UIViewController): String {
        screenNameProvider?.invoke()?.takeIf { it.isNotEmpty() }?.let { return it }
        var visible = top
        while (true) {
            visible = when (visible) {
                is UINavigationController -> visible.visibleViewController ?: break
                is UITabBarController -> visible.selectedViewController ?: break
                else -> break
            }
        }
        return NSStringFromClass(object_getClass(visible)!!).substringBefore('<')
    }

    private fun keyWindow(): UIWindow? {
        val windows = UIApplication.sharedApplication.connectedScenes
            .filterIsInstance<UIWindowScene>()
            .filter { it.activationState == UISceneActivationStateForegroundActive }
            .flatMap { it.windows.filterIsInstance<UIWindow>() }
        return windows.firstOrNull { it.isKeyWindow() } ?: windows.firstOrNull()
    }

    private fun topController(root: UIViewController?): UIViewController? {
        var top = root
        while (top?.presentedViewController != null) top = top.presentedViewController
        return top
    }
}

private typealias MotionEnded = CFunction<(COpaquePointer?, COpaquePointer?, Long, COpaquePointer?) -> Unit>

/**
 * UIKit delivers the simulator's / device's shake as `motionEnded:withEvent:` up the responder
 * chain to the window. The window's implementation is wrapped, not swapped: the original
 * (usually UIResponder's, which forwards to the next responder using the selector it was
 * called with) keeps being called with its own selector — calling it under a swizzled name
 * sends that name on to UIWindowScene, which crashes.
 */
private object ShakeHook {
    private var installed = false
    var original: CPointer<MotionEnded>? = null

    fun install() {
        if (installed) return
        installed = true
        val sel = sel_registerName("motionEnded:withEvent:")
        val cls = UIWindow.`class`()
        val method = class_getInstanceMethod(cls, sel) ?: return
        original = method_getImplementation(method)?.reinterpret()
        val wrapper = staticCFunction { self: COpaquePointer?, cmd: COpaquePointer?, motion: Long, event: COpaquePointer? ->
            if (motion == UIEventSubtypeMotionShake) LiteIosReporter.onShake()
            ShakeHook.original?.invoke(self, cmd, motion, event)
            Unit
        }
        // UIWindow normally inherits motionEnded: give it its own; if it already has one, wrap that.
        if (!class_addMethod(cls, sel, wrapper.reinterpret(), method_getTypeEncoding(method))) {
            method_setImplementation(method, wrapper.reinterpret())
        }
    }
}
