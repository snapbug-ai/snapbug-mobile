package io.snapbug.sdk.debugfeedback.recorder

/**
 * Роль по имени класса UIKit.
 *
 * Только системные классы: имя класса приложения само по себе бывает текстом
 * («ClientNameLabel»), а текст в подпись не попадает. `UILabel` намеренно
 * отсутствует — подпись «Label» бесполезна, а соблазн дочитать `.text` рядом с
 * ней слишком велик.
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
     * UIKit подсовывает приватные подклассы (`_UIButtonBarButton`), поэтому
     * сначала точное совпадение, потом — известный класс как подстрока.
     */
    fun roleFor(className: String): String? {
        roles[className]?.let { return it }
        return roles.entries.firstOrNull { className.contains(it.key) }?.value
    }
}
