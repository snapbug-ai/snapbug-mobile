@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.recorder

import kotlinx.cinterop.toKString
import platform.UIKit.UIAccessibilityIdentificationProtocol
import platform.UIKit.UIView
import platform.objc.class_getName
import platform.objc.object_getClass

/**
 * Подпись для View под пальцем у не-Compose хостов на iOS.
 *
 * Порядок и ограничение глубины обхода — общая с прочими платформами чистая
 * логика в [UiKitTapLabelChain], закреплённая тестом там. Здесь остаётся
 * только тонкий `UIView`-специфичный слой: чтение `accessibilityIdentifier`
 * (протокол `UIAccessibilityIdentification`, которым `UIView` подписан через
 * категорию `UIView (UIAccessibility)`) и имени класса через
 * `object_getClass`/`class_getName` — оба текста не читаются, см.
 * `TapLabelPrivacyTest`.
 */
internal object UiKitTapLabelResolver {

    fun resolve(view: UIView?): String? = UiKitTapLabelChain.resolve(nodeSequence(view))

    /**
     * Ленивая последовательность узлов от [view] вверх к корню окна. Не
     * обрезана по глубине сама по себе — обрезку делает
     * [UiKitTapLabelChain.resolve] через `take`, до того как у следующего
     * узла будут прочитаны поля.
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
