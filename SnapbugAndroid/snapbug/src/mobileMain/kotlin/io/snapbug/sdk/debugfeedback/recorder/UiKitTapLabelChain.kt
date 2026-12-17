package io.snapbug.sdk.debugfeedback.recorder

/**
 * One node of the view→superview chain: all the resolver needs — the identifier (label candidate)
 * and the class name (role candidate via [UiKitRoleNames]). No on-screen text here; [UiKitTapLabelChain]
 * reads no other fields.
 */
internal data class UiKitViewNode(val accessibilityIdentifier: String?, val className: String?)

/**
 * The pure part of [UiKitTapLabelResolver]: the "identifier → role by class → null" order,
 * skipping blank identifiers, and the depth limit. None of it depends on `UIView`, so it's testable
 * without a simulator; the `UIView` traversal stays a thin layer in [UiKitTapLabelResolver].
 *
 * @param nodes nodes from the tap point up to the window root, nearest first. May be an infinite
 * lazy sequence (like walking `superview` on a real tree); [take] cuts it to [MAX_DEPTH] BEFORE the
 * next nodes' fields are read.
 */
internal object UiKitTapLabelChain {

    /** `internal` so a test can pin the bound. */
    const val MAX_DEPTH = 12

    fun resolve(nodes: Sequence<UiKitViewNode>): String? {
        nodes.take(MAX_DEPTH).forEach { node ->
            node.accessibilityIdentifier?.takeIf { it.isNotBlank() }?.let { return it }
            node.className?.let(UiKitRoleNames::roleFor)?.let { return it }
        }
        return null
    }
}
