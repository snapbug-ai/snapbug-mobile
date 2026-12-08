package io.snapbug.sdk.debugfeedback.recorder

/**
 * Один узел цепочки view→superview: то немногое, что резолверу нужно знать о
 * каждом узле — идентификатор (кандидат в подпись) и имя класса (кандидат в
 * роль через [UiKitRoleNames]). Никакого текста с экрана здесь нет и быть не
 * может — [UiKitTapLabelChain] других полей не читает.
 */
internal data class UiKitViewNode(val accessibilityIdentifier: String?, val className: String?)

/**
 * Чистая часть [UiKitTapLabelResolver]: порядок «идентификатор → роль по
 * классу → null», пропуск пустого/бланкового идентификатора и ограничение
 * глубины обхода — вся эта логика не завязана на `UIView` и раньше жила
 * прямо внутри iOS-резолвера, из-за чего была недостижима для теста без
 * симулятора. `UIView`-обход остался в [UiKitTapLabelResolver] тонким слоем,
 * который лишь строит последовательность узлов и передаёт её сюда.
 *
 * @param nodes узлы от точки тапа вверх к корню окна, ближайший — первым.
 * Может быть бесконечной ленивой последовательностью (как обход `superview`
 * у реального дерева) — [take] режет её до [MAX_DEPTH] ДО чтения полей
 * следующих узлов.
 */
internal object UiKitTapLabelChain {

    /** Совпадает с прежним `MAX_DEPTH` резолвера; `internal`, чтобы тест мог закрепить границу. */
    const val MAX_DEPTH = 12

    fun resolve(nodes: Sequence<UiKitViewNode>): String? {
        nodes.take(MAX_DEPTH).forEach { node ->
            node.accessibilityIdentifier?.takeIf { it.isNotBlank() }?.let { return it }
            node.className?.let(UiKitRoleNames::roleFor)?.let { return it }
        }
        return null
    }
}
