@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.recorder

import kotlinx.cinterop.toKString
import platform.UIKit.UIAccessibilityIdentificationProtocol
import platform.UIKit.UIView
import platform.objc.class_getName
import platform.objc.object_getClass

/**
 * Label for the View under the finger in non-Compose hosts on iOS.
 *
 * Traversal order and depth limit are pure logic shared with other platforms
 * in [UiKitTapLabelChain], pinned by a test there. Only a thin
 * `UIView`-specific layer stays here: reading `accessibilityIdentifier`
 * (the `UIAccessibilityIdentification` protocol, which `UIView` adopts via the
 * `UIView (UIAccessibility)` category) and the class name via
 * `object_getClass`/`class_getName` — both texts are not readable, see
 * `TapLabelPrivacyTest`.
 */
internal object UiKitTapLabelResolver {

    fun resolve(view: UIView?): String? = UiKitTapLabelChain.resolve(nodeSequence(view))

    /**
     * Lazy sequence of nodes from [view] up to the window root. Not
     * depth-limited by itself — the limiting is done by
     * [UiKitTapLabelChain.resolve] via `take`, before the next
     * node's fields are read.
     */
    private fun nodeSequence(view: UIView?): Sequence<UiKitViewNode> = sequence {
        var node: UIView? = view
        while (node != null) {
            val identifier = (node as? UIAccessibilityIdentificationProtocol)?.accessibilityIdentifier
            val className = object_getClass(node)?.let { class_getName(it) }?.toKString()
            yield(UiKitViewNode(accessibilityIdentifier = identifier, className = className))
            node = node.superview
        }
    }
}
