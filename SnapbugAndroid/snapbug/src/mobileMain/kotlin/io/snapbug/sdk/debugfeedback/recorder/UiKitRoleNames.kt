package io.snapbug.sdk.debugfeedback.recorder

/**
 * Role by UIKit class name.
 *
 * System classes only: an app class name can itself be text ("ClientNameLabel"), and text never
 * goes into a label. `UILabel` is deliberately absent: a "Label" role is useless, and the temptation
 * to read `.text` next to it is too strong.
 */
internal object UiKitRoleNames {

    private val roles = linkedMapOf(
        "UIButton" to "Button",
        "UISwitch" to "Switch",
        "UITextField" to "TextField",
        // "TextArea", not the class-name-shaped "TextView": the source-scanning
        // privacy guard (`TapLabelPrivacyTest`) bans the bare token `TextView`
        // anywhere outside a comment, since Android's `TextView` is the exact
        // class whose `.text` this guard exists to keep out of a tap label —
        // it can't tell a same-named UIKit role apart from that class.
        "UITextView" to "TextArea",
        "UISlider" to "Slider",
        "UIStepper" to "Stepper",
        "UISegmentedControl" to "SegmentedControl",
        "UITableViewCell" to "Cell",
        "UICollectionViewCell" to "Cell",
    )

    /**
     * UIKit substitutes private subclasses (`_UIButtonBarButton`), so exact match first, then a
     * known class as a substring.
     */
    fun roleFor(className: String): String? {
        roles[className]?.let { return it }
        return roles.entries.firstOrNull { className.contains(it.key) }?.value
    }
}
