@file:OptIn(ExperimentalForeignApi::class)

package io.snapbug.annotation

import kotlinx.cinterop.ExperimentalForeignApi
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSAttributedString
import platform.Foundation.NSMutableAttributedString
import platform.Foundation.appendAttributedString
import platform.Foundation.create
import platform.UIKit.NSFontAttributeName
import platform.UIKit.NSForegroundColorAttributeName
import platform.UIKit.UIAction
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeCustom
import platform.UIKit.UIColor
import platform.UIKit.UIControlContentHorizontalAlignmentRight
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UIFont
import platform.UIKit.UIFontWeightMedium
import platform.UIKit.UIImage
import platform.UIKit.UIImageSymbolConfiguration
import platform.UIKit.UIImageView
import platform.UIKit.UILabel
import platform.UIKit.UILayoutConstraintAxisVertical
import platform.UIKit.UIMenu
import platform.UIKit.UIMenuElementState
import platform.UIKit.UIScreen
import platform.UIKit.UISemanticContentAttributeForceRightToLeft
import platform.UIKit.UIStackView
import platform.UIKit.UIStackViewAlignmentCenter
import platform.UIKit.UISwitch
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIView
import platform.UIKit.UIAccessibilityTraitButton
import platform.UIKit.UIAccessibilityTraitSelected
import platform.UIKit.accessibilityTraits
import platform.UIKit.setAccessibilityLabel
import platform.UIKit.setAccessibilityValue

/**
 * UIKit twin of the Compose `RunOptionsBlock`: the "More options" block of the report sheet. A
 * collapsed header (title, one-line summary with non-default parts in the accent color, chevron)
 * opens how-to-fix, auto-approve and verification rows. Plain state + callbacks from
 * [ReportSheetRunOptions]; the host calls [update] on every change. Starts collapsed, [update]
 * never changes that. Toggling calls [onHeightChanged] so the host can re-measure its layout.
 * Main thread only.
 */
class RunOptionsView(theme: ReportSheetTheme) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {

    private val colors = theme.colors(
        systemInDarkMode = UIScreen.mainScreen.traitCollection.userInterfaceStyle ==
            UIUserInterfaceStyle.UIUserInterfaceStyleDark,
    )
    private val accent = colors.accent.ui()
    private val accentText = colors.accentText.ui()
    private val primary = colors.onSurface.ui()
    private val muted = colors.mutedText.ui()

    private var expanded = false
    private val header = UIButton.buttonWithType(UIButtonTypeCustom)

    /** Called after the block grew or shrank; the host re-lays out (and re-measures its sheet). */
    var onHeightChanged: (() -> Unit)? = null

    private val titleLabel = UILabel().apply {
        font = UIFont.systemFontOfSize(14.0)
        textColor = primary
    }
    private val summaryLabel = UILabel().apply { numberOfLines = 1 }
    private val chevron = UIImageView().apply {
        tintColor = muted
        translatesAutoresizingMaskIntoConstraints = false
        widthAnchor.constraintEqualToConstant(16.0).active = true
        heightAnchor.constraintEqualToConstant(16.0).active = true
    }
    private val details = UIStackView().apply {
        axis = UILayoutConstraintAxisVertical
        spacing = 4.0
        hidden = true
    }
    private val root = UIStackView().apply {
        axis = UILayoutConstraintAxisVertical
        spacing = 4.0
        translatesAutoresizingMaskIntoConstraints = false
    }

    init {
        val textColumn = UIStackView(listOf(titleLabel, summaryLabel)).apply {
            axis = UILayoutConstraintAxisVertical
            spacing = 2.0
        }
        val headerRow = UIStackView(listOf(textColumn, chevron)).apply {
            alignment = UIStackViewAlignmentCenter
            spacing = 8.0
            userInteractionEnabled = false
            translatesAutoresizingMaskIntoConstraints = false
        }
        // The whole header is one tap target; its content only draws.
        header.apply {
            addAction(UIAction.actionWithHandler { _ -> toggle() }, UIControlEventTouchUpInside)
            addSubview(headerRow)
            translatesAutoresizingMaskIntoConstraints = false
            heightAnchor.constraintGreaterThanOrEqualToConstant(MIN_ROW).active = true
        }
        headerRow.topAnchor.constraintEqualToAnchor(header.topAnchor, 4.0).active = true
        headerRow.bottomAnchor.constraintEqualToAnchor(header.bottomAnchor, -4.0).active = true
        headerRow.leadingAnchor.constraintEqualToAnchor(header.leadingAnchor).active = true
        headerRow.trailingAnchor.constraintEqualToAnchor(header.trailingAnchor).active = true
        root.addArrangedSubview(header)
        root.addArrangedSubview(details)
        addSubview(root)
        root.topAnchor.constraintEqualToAnchor(topAnchor).active = true
        root.bottomAnchor.constraintEqualToAnchor(bottomAnchor).active = true
        root.leadingAnchor.constraintEqualToAnchor(leadingAnchor).active = true
        root.trailingAnchor.constraintEqualToAnchor(trailingAnchor).active = true
        applyChevron()
    }

    /** Latest options from the host; row actions read their callbacks from here. */
    private var current: ReportSheetRunOptions? = null

    /** What the rows show now; the rows are rebuilt only when this changes. */
    private var shownRows: RowsSnapshot? = null

    /** Updated in place: a rebuild on its own toggle would cut the switch animation. */
    private var autoApproveSwitch: UISwitch? = null

    /**
     * Shows [options]; the expanded state stays as it is. The host pushes a new instance on every
     * change of the sheet (the voice timer ticks every second), so the rows are rebuilt only when
     * what they show changed: rebuilding would close an open picker menu and cut the switch animation.
     */
    fun update(options: ReportSheetRunOptions) {
        current = options
        titleLabel.text = options.title
        header.setAccessibilityLabel(options.title)
        header.setAccessibilityValue(options.summaryText())
        summaryLabel.attributedText = summaryText(options)
        val rows = RowsSnapshot.of(options)
        if (rows == shownRows) {
            autoApproveSwitch?.let { if (it.on != options.autoApprove) it.setOn(options.autoApprove, animated = false) }
            return
        }
        shownRows = rows
        details.arrangedSubviews.forEach { (it as? UIView)?.removeFromSuperview() }
        details.addArrangedSubview(pickerRow(options.howLabel, options.howOptions, options.selectedHowLabel()) { current?.howOptions })
        details.addArrangedSubview(autoApproveRow(options))
        val disabled = options.verifyDisabledText
        details.addArrangedSubview(
            if (disabled == null) {
                pickerRow(options.verifyLabel, options.verifyOptions, options.selectedVerifyLabel()) { current?.verifyOptions }
            } else {
                disabledRow(options.verifyLabel, disabled)
            },
        )
    }

    private fun toggle() {
        expanded = !expanded
        details.hidden = !expanded
        applyChevron()
        onHeightChanged?.invoke()
    }

    private fun applyChevron() {
        // Expanded state without text (this module has no localized strings): the selected trait.
        header.accessibilityTraits =
            if (expanded) UIAccessibilityTraitButton or UIAccessibilityTraitSelected else UIAccessibilityTraitButton
        chevron.image = UIImage.systemImageNamed(
            if (expanded) "chevron.up" else "chevron.down",
            withConfiguration = UIImageSymbolConfiguration.configurationWithPointSize(13.0),
        )
    }

    private fun summaryText(options: ReportSheetRunOptions): NSAttributedString {
        val font = UIFont.systemFontOfSize(12.0)
        val result = NSMutableAttributedString()
        fun append(value: String, color: UIColor) = result.appendAttributedString(
            NSAttributedString.create(
                string = value,
                attributes = mapOf<Any?, Any?>(NSFontAttributeName to font, NSForegroundColorAttributeName to color),
            ),
        )
        options.summary.forEachIndexed { index, part ->
            if (index > 0) append(" · ", muted)
            append(part.text, if (part.accent) accentText else muted)
        }
        return result
    }

    private fun rowLabel(value: String, color: UIColor = primary) = UILabel().apply {
        this.text = value
        font = UIFont.systemFontOfSize(14.0)
        textColor = color
        numberOfLines = 2
    }

    /** [latest] gives the host's current choices at tap time, so a skipped rebuild never runs a stale callback. */
    private fun pickerRow(
        label: String,
        choices: List<ReportSheetChoice>,
        selected: String?,
        latest: () -> List<ReportSheetChoice>?,
    ): UIView {
        val button = UIButton.buttonWithType(UIButtonTypeCustom).apply {
            setTitle(selected.orEmpty(), UIControlStateNormal)
            setTitleColor(accentText, UIControlStateNormal)
            titleLabel?.font = UIFont.systemFontOfSize(14.0, UIFontWeightMedium)
            contentHorizontalAlignment = UIControlContentHorizontalAlignmentRight
            setImage(
                UIImage.systemImageNamed(
                    "chevron.down",
                    withConfiguration = UIImageSymbolConfiguration.configurationWithPointSize(11.0),
                ),
                UIControlStateNormal,
            )
            tintColor = accentText
            // Chevron after the title.
            semanticContentAttribute = UISemanticContentAttributeForceRightToLeft
            enabled = choices.isNotEmpty()
            menu = UIMenu.menuWithChildren(
                choices.mapIndexed { index, choice ->
                    UIAction.actionWithTitle(choice.label, image = null, identifier = null) { _ ->
                        latest()?.getOrNull(index)?.onSelect()
                    }
                        .apply { state = if (choice.selected) UIMenuElementState.UIMenuElementStateOn else UIMenuElementState.UIMenuElementStateOff }
                },
            )
            showsMenuAsPrimaryAction = true
            setAccessibilityLabel("$label: ${selected.orEmpty()}")
            heightAnchor.constraintGreaterThanOrEqualToConstant(MIN_ROW).active = true
        }
        return UIStackView(listOf(rowLabel(label), button)).apply {
            alignment = UIStackViewAlignmentCenter
            spacing = 8.0
        }
    }

    private fun autoApproveRow(options: ReportSheetRunOptions): UIView {
        val hint = rowLabel(options.autoApproveHint, muted).apply { font = UIFont.systemFontOfSize(12.0) }
        val labels = UIStackView(listOf(rowLabel(options.autoApproveLabel), hint)).apply {
            axis = UILayoutConstraintAxisVertical
            spacing = 2.0
        }
        val toggle = UISwitch().apply {
            setOn(options.autoApprove, animated = false)
            setAccessibilityLabel(options.autoApproveLabel)
            onTintColor = accent
            addAction(UIAction.actionWithHandler { _ -> current?.onAutoApprove(on) }, UIControlEventValueChanged)
        }
        autoApproveSwitch = toggle
        return UIStackView(listOf(labels, toggle)).apply {
            alignment = UIStackViewAlignmentCenter
            spacing = 8.0
            heightAnchor.constraintGreaterThanOrEqualToConstant(MIN_ROW).active = true
        }
    }

    private fun disabledRow(label: String, value: String): UIView {
        val grey = muted.colorWithAlphaComponent(0.6)
        return UIStackView(listOf(rowLabel(label, grey), rowLabel(value, grey))).apply {
            alignment = UIStackViewAlignmentCenter
            spacing = 8.0
            heightAnchor.constraintGreaterThanOrEqualToConstant(MIN_ROW).active = true
        }
    }
}

private const val MIN_ROW = 44.0

/** The visible content of the rows of [ReportSheetRunOptions], without its callbacks and the switch state. */
private data class RowsSnapshot(
    val howLabel: String,
    val how: List<Pair<String, Boolean>>,
    val autoApproveLabel: String,
    val autoApproveHint: String,
    val verifyLabel: String,
    val verify: List<Pair<String, Boolean>>,
    val verifyDisabledText: String?,
) {
    companion object {
        fun of(options: ReportSheetRunOptions) = RowsSnapshot(
            howLabel = options.howLabel,
            how = options.howOptions.map { it.label to it.selected },
            autoApproveLabel = options.autoApproveLabel,
            autoApproveHint = options.autoApproveHint,
            verifyLabel = options.verifyLabel,
            verify = options.verifyOptions.map { it.label to it.selected },
            verifyDisabledText = options.verifyDisabledText,
        )
    }
}
