@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package io.snapbug.annotation

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import platform.CoreGraphics.CGRectMake
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGSizeMake
import platform.UIKit.UIDevice
import platform.UIKit.UILayoutConstraintAxisHorizontal
import platform.UIKit.UISheetPresentationControllerDetentIdentifierLarge
import platform.UIKit.UISheetPresentationControllerDetentIdentifierMedium
import kotlin.math.abs
import kotlin.math.min
import platform.Foundation.NSSelectorFromString
import platform.UIKit.NSLayoutConstraint
import platform.UIKit.NSTextAlignmentCenter
import platform.UIKit.NSTextAlignmentRight
import platform.UIKit.UIAction
import platform.UIKit.UIAdaptivePresentationControllerDelegateProtocol
import platform.UIKit.UIBezierPath
import platform.UIKit.UIButton
import platform.UIKit.UIButtonConfiguration
import platform.UIKit.UIButtonConfigurationCornerStyleCapsule
import platform.UIKit.UIButtonTypeSystem
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UIEdgeInsetsMake
import platform.UIKit.UIFont
import platform.UIKit.UIFontWeightMedium
import platform.UIKit.UIFontWeightSemibold
import platform.UIKit.UIScreen
import platform.UIKit.UIStackViewDistributionFillEqually
import platform.UIKit.UIImage
import platform.UIKit.UIImageSymbolConfiguration
import platform.UIKit.UIImageRenderingMode
import platform.UIKit.UIImageView
import platform.UIKit.UILabel
import platform.UIKit.UILayoutConstraintAxisVertical
import platform.UIKit.UILayoutPriorityDefaultHigh
import platform.UIKit.NSLayoutRelationEqual
import platform.UIKit.NSLayoutAttributeWidth
import platform.UIKit.UIModalPresentationPageSheet
import platform.UIKit.UIPresentationController
import platform.UIKit.UIScrollView
import platform.UIKit.UIScrollViewKeyboardDismissMode
import platform.UIKit.UISheetPresentationControllerDetent
import platform.UIKit.UIStackView
import platform.UIKit.UIStackViewAlignmentCenter
import platform.UIKit.UIStackViewAlignmentTop
import platform.UIKit.UISwitch
import platform.UIKit.UITapGestureRecognizer
import platform.UIKit.UITextView
import platform.UIKit.UITextViewDelegateProtocol
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIView
import platform.UIKit.UIControlContentHorizontalAlignmentLeft
import platform.UIKit.UIViewContentMode
import platform.UIKit.UIViewController
import platform.UIKit.contentEdgeInsets
import platform.UIKit.keyboardLayoutGuide
import platform.UIKit.modalInPresentation
import platform.UIKit.setAccessibilityLabel
import platform.UIKit.sheetPresentationController
import platform.UIKit.titleEdgeInsets
import platform.darwin.NSObject

/**
 * What the full SDK adds to the iOS report sheet — the UIKit twin of the Android
 * `ReportSheetExtras` (androidMain), minus the icons: UIKit draws SF Symbols. `null` in
 * [ReportSheetController] is the plain `snapbug-lite` sheet: no header ✕, no slots, exactly the
 * lite release layout.
 */
class ReportSheetExtras(
    val closeDescription: String,
    val recordVideo: ReportSheetRecordVideo? = null,
    val mic: ReportSheetMic? = null,
    val shake: ReportSheetShake? = null,
    val links: List<ReportSheetLink> = emptyList(),
    /** "Video added": the sheet carries a recorded video, shown as a plaque under the description. */
    val videoAttached: String? = null,
    /** "More options" block above Send (full SDK only); `null` hides it, as in `snapbug-lite`. */
    val runOptions: ReportSheetRunOptions? = null,
)

/**
  * The iOS report sheet shared by `snapbug-lite` and the full SDK, the UIKit twin of the
 * Compose `ReportSheet` (androidMain): a system page sheet over the app with a thumbnail of the
 * screenshot (or a video frame, [previewIsVideo]), a description and Send.
 *
 * A tap on the thumbnail calls [onMarkUp] — the host presents its own editor over this sheet
 * (lite: the arrow editor; full SDK: the annotation editor) and hands the marks back through
 * [setPreview]; `null` leaves a static thumbnail with no caption (a video, which the desktop
 * cuts into frames). Send calls [onSend] with the description; the host drives [setSending] and
 * dismisses the sheet itself once the report is out. A swipe down or the header ✕ closes the
 * sheet and calls [onDismissed] (not called when the host dismisses it).
 *
 * The slots of [extras] are optional; their live state (mic recording, shake switch, link badges)
 * is pushed with [setExtras]. Graphite colors from design-tokens (theme `dark`), like the Android
 * SDK. Main thread only.
 */
class ReportSheetController(
    private val preview: UIImage,
    private val strings: ReportSheetStrings,
    private val onMarkUp: (() -> Unit)?,
    private val onSend: (description: String) -> Unit,
    private val onDismissed: () -> Unit = {},
    private var extras: ReportSheetExtras? = null,
    private val previewIsVideo: Boolean = false,
    private val initialDescription: String = "",
    /** The host app's colors; graphite by default. [ReportSheetMode.SYSTEM] follows the device. */
    private val theme: ReportSheetTheme = ReportSheetTheme.Dark,
) : UIViewController(nibName = null, bundle = null), UIAdaptivePresentationControllerDelegateProtocol {

    private val colors = SheetPalette(
        theme.colors(
            systemInDarkMode = UIScreen.mainScreen.traitCollection.userInterfaceStyle ==
                UIUserInterfaceStyle.UIUserInterfaceStyleDark,
        ),
    )

    private var sending = false

    private val thumbnail = UIImageView()
    private val badge = UILabel()
    private val textView = UITextView()
    private val placeholder = UILabel()
    private val sendButton = UIButton.buttonWithType(UIButtonTypeSystem)
    private val markUpButton = UIButton.buttonWithType(UIButtonTypeSystem)

    // Slots — created only when [extras] has them at load time.
    private var micButton: UIButton? = null
    private var micLabel: UILabel? = null
    /** Live waveform under the field while a voice note records ([pushVoiceLevel] / [hideVoiceMeter]). */
    private var voiceMeter: VoiceMeterView? = null
    private var recordButton: UIButton? = null
    private var shakeSwitch: UISwitch? = null
    private var linksRow: UIStackView? = null
    private var runOptionsView: RunOptionsView? = null
    private var closeButton: UIButton? = null

    /** What the user typed; the host reads it on Send or when it reopens the sheet. */
    val reportText: String get() = textView.text

    // UITextView holds its delegate weakly: this field keeps it alive.
    private val textDelegate = SheetTextDelegate(
        onChange = {
            placeholder.hidden = it.isNotEmpty()
            fitTextHeight()
        },
        onEditing = { editing ->
            textView.layer.borderColor = (if (editing) colors.accent else colors.outline).CGColor
            selectDetent(if (editing) largeDetentId() else compactDetentId())
        },
    )

    /** The field grows with the text from a few lines up to a cap, then scrolls. */
    private var textHeight: NSLayoutConstraint? = null

    /** The content column; its height is the compact detent (iOS 16+). */
    private var column: UIView? = null

    /**
     * Measured content height for the compact detent, 0 until the first layout. A holder, not a
     * field: the detent's resolver captures it, and capturing the controller would make a cycle
     * (controller → presentation controller → detent → resolver → controller).
     */
    private val measured = MeasuredHeight()

    init {
        modalPresentationStyle = UIModalPresentationPageSheet
        overrideUserInterfaceStyle =
            if (colors.isDark) UIUserInterfaceStyle.UIUserInterfaceStyleDark else UIUserInterfaceStyle.UIUserInterfaceStyleLight
        sheetPresentationController?.let { sheet ->
            // Compact like ChatGPT's report sheet: content height, at most ~⅔ of the
            // screen, the app visible above. iOS 15 has no custom detents — medium there.
            val compact = if (customDetentsAvailable) {
                val height = measured
                UISheetPresentationControllerDetent.customDetentWithIdentifier(COMPACT_DETENT) { context ->
                    val cap = (context?.maximumDetentValue ?: 0.0) * SHEET_MAX_FRACTION
                    if (height.value > 0.0) min(height.value, cap) else cap
                }
            } else {
                UISheetPresentationControllerDetent.mediumDetent()
            }
            sheet.detents = listOf(compact, UISheetPresentationControllerDetent.largeDetent())
            sheet.selectedDetentIdentifier = compactDetentId()
            sheet.prefersGrabberVisible = true
            sheet.preferredCornerRadius = 22.0
        }
        // Swipe-down dismissal reaches the host through presentationControllerDidDismiss.
        sheetPresentationController?.delegate = this
    }

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = colors.card

        val title = UILabel().apply {
            text = strings.title
            font = UIFont.systemFontOfSize(17.0, UIFontWeightSemibold)
            textColor = colors.text
        }

        thumbnail.image = preview
        thumbnail.contentMode = UIViewContentMode.UIViewContentModeScaleAspectFill
        thumbnail.clipsToBounds = true
        thumbnail.layer.cornerRadius = 12.0
        thumbnail.layer.borderWidth = 1.0
        thumbnail.layer.borderColor = colors.outline.CGColor
        if (onMarkUp != null) {
            thumbnail.userInteractionEnabled = true
            thumbnail.setAccessibilityLabel(strings.markUp)
            thumbnail.addGestureRecognizer(UITapGestureRecognizer(this, NSSelectorFromString("openEditor")))
        }
        if (previewIsVideo) addPlayGlyph()

        badge.font = UIFont.systemFontOfSize(11.0, UIFontWeightSemibold)
        badge.textColor = colors.onAccent
        badge.backgroundColor = colors.accent
        badge.textAlignment = NSTextAlignmentCenter
        badge.layer.cornerRadius = 9.0
        badge.clipsToBounds = true
        badge.hidden = true

        markUpButton.setTitle(strings.markUp, UIControlStateNormal)
        markUpButton.setTitleColor(colors.accentText, UIControlStateNormal)
        markUpButton.titleLabel?.font = UIFont.systemFontOfSize(13.0, UIFontWeightMedium)
        markUpButton.addTarget(this, NSSelectorFromString("openEditor"), UIControlEventTouchUpInside)
        markUpButton.hidden = onMarkUp == null

        val thumbColumn = UIStackView(listOf(thumbnail, markUpButton)).apply {
            axis = UILayoutConstraintAxisVertical
            spacing = 2.0
            alignment = UIStackViewAlignmentCenter
        }

        textView.backgroundColor = colors.field
        textView.textColor = colors.text
        textView.font = UIFont.systemFontOfSize(16.0)
        textView.tintColor = colors.accent
        textView.layer.cornerRadius = 12.0
        textView.layer.borderWidth = 1.0
        textView.layer.borderColor = colors.outline.CGColor
        textView.textContainerInset = UIEdgeInsetsMake(12.0, 8.0, 12.0, if (extras?.mic != null) 44.0 else 8.0)
        textView.delegate = textDelegate
        textView.text = initialDescription

        placeholder.text = strings.describe
        placeholder.font = UIFont.systemFontOfSize(16.0)
        placeholder.textColor = colors.textSecondary
        placeholder.hidden = initialDescription.isNotEmpty()

        val textSide: UIView = textColumn(extras)
        if (textSide !== textView) {
            // Neither stack has an intrinsic width, so the row was free to hand the spare width to the
            // thumbnail column and squeeze the field to nothing. Keep the column as narrow as the
            // thumbnail; a wider record chip still widens it (stack items are required to fit).
            NSLayoutConstraint.constraintWithItem(
                thumbColumn, NSLayoutAttributeWidth, NSLayoutRelationEqual,
                thumbnail, NSLayoutAttributeWidth, 1.0, 0.0,
            ).apply { priority = UILayoutPriorityDefaultHigh }.active = true
        }
        val row = UIStackView(listOf(thumbColumn, textSide)).apply {
            spacing = 12.0
            alignment = UIStackViewAlignmentTop
        }

        sendButton.configuration = primaryButton(strings.send, colors)
        sendButton.addTarget(this, NSSelectorFromString("send"), UIControlEventTouchUpInside)

        val currentExtras = extras
        val content = if (currentExtras == null) {
            UIStackView(listOf(title, row, sendButton))
        } else {
            UIStackView(
                buildList {
                    add(headerRow(title, currentExtras))
                    add(row)
                    currentExtras.shake?.let { add(shakeRow(it)) }
                    if (currentExtras.runOptions != null) add(runOptionsRow())
                    add(sendRow(currentExtras))
                    if (currentExtras.links.isNotEmpty()) add(UIStackView().also { linksRow = it })
                },
            )
        }.apply {
            axis = UILayoutConstraintAxisVertical
            spacing = 12.0
            translatesAutoresizingMaskIntoConstraints = false
        }
        column = content
        badge.translatesAutoresizingMaskIntoConstraints = false
        placeholder.translatesAutoresizingMaskIntoConstraints = false
        thumbnail.addSubview(badge)
        textView.addSubview(placeholder)

        val guide = view.safeAreaLayoutGuide
        val height = textView.heightAnchor.constraintEqualToConstant(TEXT_MIN_HEIGHT).also { textHeight = it }
        val common = listOf(
            thumbnail.widthAnchor.constraintEqualToConstant(THUMB_WIDTH),
            thumbnail.heightAnchor.constraintEqualToConstant(THUMB_HEIGHT),
            height,
            sendButton.heightAnchor.constraintEqualToConstant(48.0),
            badge.topAnchor.constraintEqualToAnchor(thumbnail.topAnchor, 6.0),
            badge.trailingAnchor.constraintEqualToAnchor(thumbnail.trailingAnchor, -6.0),
            badge.heightAnchor.constraintEqualToConstant(18.0),
            badge.widthAnchor.constraintGreaterThanOrEqualToConstant(18.0),
            placeholder.topAnchor.constraintEqualToAnchor(textView.topAnchor, 12.0),
            placeholder.leadingAnchor.constraintEqualToAnchor(textView.leadingAnchor, 13.0),
        )
        if (currentExtras == null) {
            // The plain lite sheet layout.
            view.addSubview(content)
            NSLayoutConstraint.activateConstraints(
                listOf(
                    content.topAnchor.constraintEqualToAnchor(guide.topAnchor, TOP_INSET),
                    content.leadingAnchor.constraintEqualToAnchor(guide.leadingAnchor, 16.0),
                    content.trailingAnchor.constraintEqualToAnchor(guide.trailingAnchor, -16.0),
                ) + common,
            )
        } else {
            // More rows than the lite sheet: they scroll above the keyboard instead of hiding under it.
            val scroll = UIScrollView().apply {
                translatesAutoresizingMaskIntoConstraints = false
                keyboardDismissMode = UIScrollViewKeyboardDismissMode.UIScrollViewKeyboardDismissModeInteractive
                alwaysBounceVertical = true
            }
            view.addSubview(scroll)
            scroll.addSubview(content)
            val contentGuide = scroll.contentLayoutGuide
            val frame = scroll.frameLayoutGuide
            NSLayoutConstraint.activateConstraints(
                listOf(
                    scroll.topAnchor.constraintEqualToAnchor(guide.topAnchor),
                    scroll.leadingAnchor.constraintEqualToAnchor(guide.leadingAnchor),
                    scroll.trailingAnchor.constraintEqualToAnchor(guide.trailingAnchor),
                    scroll.bottomAnchor.constraintEqualToAnchor(view.keyboardLayoutGuide.topAnchor),
                    content.topAnchor.constraintEqualToAnchor(contentGuide.topAnchor, TOP_INSET),
                    content.bottomAnchor.constraintEqualToAnchor(contentGuide.bottomAnchor, -BOTTOM_INSET),
                    content.leadingAnchor.constraintEqualToAnchor(frame.leadingAnchor, 16.0),
                    content.trailingAnchor.constraintEqualToAnchor(frame.trailingAnchor, -16.0),
                ) + common,
            )
        }
        applyExtras()
    }

    // No autofocus: the sheet opens compact over the app; a tap on the field brings the
    // keyboard and lifts the sheet to the large detent, done editing — back to compact.

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        // A custom detent's height excludes the bottom safe area: UIKit adds the home-indicator
        // inset itself. Adding it here too leaves ~34 pt of empty sheet under the links.
        val height = (column?.frame?.useContents { size.height } ?: 0.0) + TOP_INSET + BOTTOM_INSET
        if (customDetentsAvailable && abs(height - measured.value) > 1.0) {
            measured.value = height
            sheetPresentationController?.invalidateDetents()
        }
    }

    private fun fitTextHeight() {
        val constraint = textHeight ?: return
        val width = textView.bounds.useContents { size.width }
        if (width <= 0.0) return
        val fitting = textView.sizeThatFits(CGSizeMake(width, Double.MAX_VALUE)).useContents { height }
        val target = fitting.coerceIn(TEXT_MIN_HEIGHT, TEXT_MAX_HEIGHT)
        if (abs(target - constraint.constant) > 0.5) constraint.constant = target
    }

    private fun selectDetent(id: String?) {
        val sheet = sheetPresentationController ?: return
        if (sheet.selectedDetentIdentifier == id) return
        sheet.animateChanges { sheet.selectedDetentIdentifier = id }
    }

    /**
     * The voice note is recording: shows the live waveform under the field (red dot, [title],
     * [elapsed] and a bar of [level] 0…1 sliding in from the right). Call ~15–20 times a second.
     */
    fun pushVoiceLevel(title: String, level: Float, elapsed: String) {
        val meter = voiceMeter ?: return
        if (!meter.isRunning) {
            meter.title = title
            meter.start()
            meter.hidden = false
            // The waveform takes the "Record video" row's place: the sheet keeps its height
            // (its compact detent is capped) and the links stay on screen.
            recordButton?.hidden = true
        }
        meter.push(level, elapsed)
    }

    /** The voice note stopped: the waveform resets and hides. */
    fun hideVoiceMeter() {
        val meter = voiceMeter ?: return
        meter.reset()
        meter.hidden = true
        recordButton?.hidden = false
    }

    /** Replaces the description — the full SDK's editor edits the same text. */
    fun setReportText(text: String) {
        textView.text = text
        placeholder.hidden = text.isNotEmpty()
        fitTextHeight()
    }

    /** New thumbnail (the screenshot with its marks burnt in) and how many marks there are. */
    fun setPreview(image: UIImage, markCount: Int) {
        thumbnail.image = image
        badge.text = " $markCount "
        badge.hidden = markCount <= 0
    }

    /** Send in flight: spinner on Send, no editor, no links, no swipe-down. */
    fun setSending(on: Boolean) {
        sending = on
        modalInPresentation = on
        markUpButton.enabled = !on
        thumbnail.userInteractionEnabled = !on && onMarkUp != null
        recordButton?.enabled = !on
        // Mid-send a link would open an SDK screen over a sheet that is about to dismiss itself.
        linksRow?.userInteractionEnabled = !on
        linksRow?.alpha = if (on) 0.4 else 1.0
        runOptionsView?.userInteractionEnabled = !on
        runOptionsView?.alpha = if (on) 0.4 else 1.0
        sendButton.configuration = primaryButton(if (on) null else strings.send, colors).apply {
            showsActivityIndicator = on
        }
    }

    /**
     * Live state of the slots: mic recording / attached label, shake switch, links and their
     * badges. Slots absent when the sheet was built stay absent.
     */
    fun setExtras(value: ReportSheetExtras) {
        extras = value
        if (isViewLoaded()) applyExtras()
    }

    @ObjCAction
    fun openEditor() {
        // Not mid-send: a successful send dismisses this sheet, and an editor on top would
        // swallow that dismissal and leave the sheet stuck.
        if (sending) return
        onMarkUp?.invoke()
    }

    @ObjCAction
    fun send() {
        if (sending) return
        onSend(textView.text)
    }

    @ObjCAction
    fun close() {
        if (sending) return
        dismissViewControllerAnimated(true) { onDismissed() }
    }

    @ObjCAction
    fun micTapped() {
        extras?.mic?.onClick?.invoke()
    }

    @ObjCAction
    fun recordTapped() {
        if (!sending) extras?.recordVideo?.onClick?.invoke()
    }

    @ObjCAction
    fun shakeChanged(sender: UISwitch) {
        extras?.shake?.onToggle?.invoke(sender.on)
    }

    override fun presentationControllerDidDismiss(presentationController: UIPresentationController) {
        onDismissed()
    }

    private fun applyExtras() {
        val current = extras ?: return
        current.mic?.let { mic ->
            micButton?.let { button ->
                val recording = mic.recording
                button.setImage(symbol(if (recording) "stop.fill" else "mic.fill", 15.0), UIControlStateNormal)
                button.tintColor = if (recording) colors.onError else colors.textSecondary
                button.backgroundColor = if (recording) colors.error else UIColor.clearColor
                button.setAccessibilityLabel(if (recording) mic.stopDescription else mic.startDescription)
            }
            micLabel?.let { label ->
                val text = mic.attachedLabel?.takeIf { !mic.recording }
                label.text = text
                label.hidden = text == null
            }
        }
        current.shake?.let { shake -> shakeSwitch?.setOn(shake.enabled, animated = false) }
        current.runOptions?.let { runOptions -> runOptionsView?.update(runOptions) }
        linksRow?.let { row -> fillLinks(row, current.links) }
    }

    private fun headerRow(title: UILabel, extras: ReportSheetExtras): UIView {
        val close = UIButton.buttonWithType(UIButtonTypeSystem).apply {
            setImage(symbol("xmark", 15.0), UIControlStateNormal)
            tintColor = colors.textSecondary
            setAccessibilityLabel(extras.closeDescription)
            addTarget(this@ReportSheetController, NSSelectorFromString("close"), UIControlEventTouchUpInside)
            translatesAutoresizingMaskIntoConstraints = false
            widthAnchor.constraintEqualToConstant(32.0).active = true
            heightAnchor.constraintEqualToConstant(32.0).active = true
        }
        closeButton = close
        return UIStackView(listOf(title, close)).apply {
            alignment = UIStackViewAlignmentCenter
        }
    }

    /**
     * The description field (with the mic inside it on the right), and under it the one-line
      * "● Record video" chip on the left and "Audio 0:12" on the right. The lite sheet has neither
     * slot — then it is just the field.
     */
    private fun textColumn(extras: ReportSheetExtras?): UIView {
        val mic = extras?.mic
        val video = extras?.videoAttached
        if (mic == null && video == null) return textView
        val box: UIView = if (mic == null) textView else UIView().also { box ->
            textView.translatesAutoresizingMaskIntoConstraints = false
            box.addSubview(textView)
            val button = UIButton.buttonWithType(UIButtonTypeSystem).apply {
                layer.cornerRadius = 16.0
                clipsToBounds = true
                addTarget(this@ReportSheetController, NSSelectorFromString("micTapped"), UIControlEventTouchUpInside)
                translatesAutoresizingMaskIntoConstraints = false
            }
            micButton = button
            box.addSubview(button)
            NSLayoutConstraint.activateConstraints(
                listOf(
                    textView.topAnchor.constraintEqualToAnchor(box.topAnchor),
                    textView.leadingAnchor.constraintEqualToAnchor(box.leadingAnchor),
                    textView.trailingAnchor.constraintEqualToAnchor(box.trailingAnchor),
                    textView.bottomAnchor.constraintEqualToAnchor(box.bottomAnchor),
                    button.widthAnchor.constraintEqualToConstant(32.0),
                    button.heightAnchor.constraintEqualToConstant(32.0),
                    button.trailingAnchor.constraintEqualToAnchor(textView.trailingAnchor, -6.0),
                    button.centerYAnchor.constraintEqualToAnchor(textView.centerYAnchor),
                ),
            )
        }
        val rows = mutableListOf(box)
        if (mic != null) {
            rows += VoiceMeterView(
                title = "",
                accent = colors.accent,
                textColor = colors.text,
                mutedTextColor = colors.textSecondary,
                dotColor = colors.error,
            ).apply {
                hidden = true
                translatesAutoresizingMaskIntoConstraints = false
                heightAnchor.constraintEqualToConstant(VOICE_METER_HEIGHT).active = true
            }.also { voiceMeter = it }
            rows += UILabel().apply {
                font = UIFont.systemFontOfSize(12.0)
                textColor = colors.textSecondary
                textAlignment = NSTextAlignmentRight
                hidden = true
            }.also { micLabel = it }
        }
        video?.let { rows += videoPlaque(it) }
        return UIStackView(rows).apply {
            axis = UILayoutConstraintAxisVertical
            spacing = 8.0
        }
    }

    /**
      * Send row: a small round "● record video" button left of Send (its label is
     * the accessibility label). Without the slot — Send alone, full width.
     */
    private fun sendRow(extras: ReportSheetExtras): UIView {
        val record = extras.recordVideo ?: return sendButton
        val button = UIButton.buttonWithType(UIButtonTypeSystem).apply {
            setImage(
                symbol("record.circle.fill", 18.0)?.imageWithTintColor(
                    colors.error,
                    renderingMode = UIImageRenderingMode.UIImageRenderingModeAlwaysOriginal,
                ),
                UIControlStateNormal,
            )
            setAccessibilityLabel(record.label)
            backgroundColor = colors.tonal
            layer.cornerRadius = CONTROL_HEIGHT / 2
            addTarget(this@ReportSheetController, NSSelectorFromString("recordTapped"), UIControlEventTouchUpInside)
            translatesAutoresizingMaskIntoConstraints = false
            widthAnchor.constraintEqualToConstant(CONTROL_HEIGHT).active = true
            heightAnchor.constraintEqualToConstant(CONTROL_HEIGHT).active = true
        }
        recordButton = button
        return UIStackView(listOf(button, sendButton)).apply {
            spacing = 8.0
            alignment = UIStackViewAlignmentCenter
        }
    }

    /** "Video added": a neutral plaque under the description of a video report. */
    private fun videoPlaque(label: String): UIView =
        UIButton.buttonWithType(UIButtonTypeSystem).apply {
            setImage(
                symbol("record.circle.fill", 12.0)?.imageWithTintColor(
                    colors.error,
                    renderingMode = UIImageRenderingMode.UIImageRenderingModeAlwaysOriginal,
                ),
                UIControlStateNormal,
            )
            setTitle(label, UIControlStateNormal)
            setTitleColor(colors.text, UIControlStateNormal)
            titleLabel?.font = UIFont.systemFontOfSize(14.0, UIFontWeightMedium)
            contentHorizontalAlignment = UIControlContentHorizontalAlignmentLeft
            contentEdgeInsets = UIEdgeInsetsMake(0.0, 12.0, 0.0, 16.0)
            titleEdgeInsets = UIEdgeInsetsMake(0.0, 8.0, 0.0, -8.0)
            backgroundColor = colors.tonal
            layer.cornerRadius = 12.0
            userInteractionEnabled = false
            translatesAutoresizingMaskIntoConstraints = false
            heightAnchor.constraintEqualToConstant(40.0).active = true
        }

    private fun runOptionsRow(): UIView = RunOptionsView(theme).also { block ->
        block.onHeightChanged = {
            view.setNeedsLayout()
            view.layoutIfNeeded()
        }
        runOptionsView = block
    }

    private fun shakeRow(shake: ReportSheetShake): UIView {
        val label = UILabel().apply {
            text = shake.label
            font = UIFont.systemFontOfSize(14.0)
            textColor = colors.text
            numberOfLines = 2
        }
        val toggle = UISwitch().apply {
            setOn(shake.enabled, animated = false)
            onTintColor = colors.accent
            addTarget(this@ReportSheetController, NSSelectorFromString("shakeChanged:"), UIControlEventValueChanged)
        }
        shakeSwitch = toggle
        return UIStackView(listOf(label, toggle)).apply {
            alignment = UIStackViewAlignmentCenter
            spacing = 8.0
        }
    }

    /**
      * The bottom row: two equal pills with SF Symbols. "Tasks" with its unread counter,
      * and "Connect" (accent-tinted, no desktop yet) or "Ask AI" (connected, with a green dot).
     */
    private fun fillLinks(row: UIStackView, links: List<ReportSheetLink>) {
        row.arrangedSubviews.forEach { (it as? UIView)?.removeFromSuperview() }
        row.axis = UILayoutConstraintAxisHorizontal
        row.distribution = UIStackViewDistributionFillEqually
        row.spacing = 8.0
        links.forEach { row.addArrangedSubview(linkPill(it)) }
    }

    private fun linkPill(link: ReportSheetLink): UIView {
        val connect = link.kind == ReportSheetLinkKind.CONNECT
        val pill = UIButton.buttonWithType(UIButtonTypeSystem).apply {
            backgroundColor = if (connect) colors.accentTonal else colors.tonal
            layer.cornerRadius = 12.0
            setAccessibilityLabel(if (link.badge > 0) "${link.label}, ${link.badge}" else link.label)
            addAction(UIAction.actionWithHandler { _ -> if (!sending) link.onClick() }, UIControlEventTouchUpInside)
            translatesAutoresizingMaskIntoConstraints = false
            heightAnchor.constraintEqualToConstant(CONTROL_HEIGHT).active = true
        }
        val parts = mutableListOf<UIView>()
        val symbolName = when (link.kind) {
            ReportSheetLinkKind.ISSUES -> "list.bullet.rectangle"
            ReportSheetLinkKind.ASK_AI -> "sparkles"
            ReportSheetLinkKind.CONNECT -> "link"
            ReportSheetLinkKind.OTHER -> null
        }
        symbolName?.let { name ->
            parts += UIImageView(symbol(name, 15.0)).apply {
                tintColor = if (link.kind == ReportSheetLinkKind.ISSUES) colors.textSecondary else colors.accentText
                contentMode = UIViewContentMode.UIViewContentModeScaleAspectFit
            }
        }
        parts += UILabel().apply {
            text = link.label
            font = UIFont.systemFontOfSize(15.0, UIFontWeightMedium)
            textColor = if (connect) colors.accentText else colors.text
            numberOfLines = 1
        }
        if (link.badge > 0) {
            parts += UILabel().apply {
                text = " ${if (link.badge > 99) "99+" else link.badge.toString()} "
                font = UIFont.systemFontOfSize(11.0, UIFontWeightSemibold)
                textColor = colors.onError
                backgroundColor = colors.error
                textAlignment = NSTextAlignmentCenter
                layer.cornerRadius = 8.0
                clipsToBounds = true
                translatesAutoresizingMaskIntoConstraints = false
                heightAnchor.constraintEqualToConstant(16.0).active = true
                widthAnchor.constraintGreaterThanOrEqualToConstant(16.0).active = true
            }
        }
        if (link.kind == ReportSheetLinkKind.ASK_AI) {
            parts += UIView().apply {
                backgroundColor = colors.ok
                layer.cornerRadius = 3.0
                translatesAutoresizingMaskIntoConstraints = false
                widthAnchor.constraintEqualToConstant(6.0).active = true
                heightAnchor.constraintEqualToConstant(6.0).active = true
            }
        }
        val content = UIStackView(parts).apply {
            alignment = UIStackViewAlignmentCenter
            spacing = 8.0
            userInteractionEnabled = false
            translatesAutoresizingMaskIntoConstraints = false
        }
        pill.addSubview(content)
        NSLayoutConstraint.activateConstraints(
            listOf(
                content.centerXAnchor.constraintEqualToAnchor(pill.centerXAnchor),
                content.centerYAnchor.constraintEqualToAnchor(pill.centerYAnchor),
                content.leadingAnchor.constraintGreaterThanOrEqualToAnchor(pill.leadingAnchor, 10.0),
                content.trailingAnchor.constraintLessThanOrEqualToAnchor(pill.trailingAnchor, -10.0),
            ),
        )
        return pill
    }

    /** A white triangle on a dark disc: the thumbnail is a video frame. Drawn, not a glyph. */
    private fun addPlayGlyph() {
        val size = 36.0
        val disc = UIView(frame = CGRectMake(0.0, 0.0, size, size)).apply {
            backgroundColor = UIColor.blackColor.colorWithAlphaComponent(0.55)
            layer.cornerRadius = size / 2
            userInteractionEnabled = false
            translatesAutoresizingMaskIntoConstraints = false
        }
        val triangle = platform.QuartzCore.CAShapeLayer().apply {
            path = UIBezierPath().apply {
                moveToPoint(platform.CoreGraphics.CGPointMake(size * 0.40, size * 0.30))
                addLineToPoint(platform.CoreGraphics.CGPointMake(size * 0.72, size * 0.50))
                addLineToPoint(platform.CoreGraphics.CGPointMake(size * 0.40, size * 0.70))
                closePath()
            }.CGPath
            fillColor = UIColor.whiteColor.CGColor
        }
        disc.layer.addSublayer(triangle)
        thumbnail.addSubview(disc)
        NSLayoutConstraint.activateConstraints(
            listOf(
                disc.widthAnchor.constraintEqualToConstant(size),
                disc.heightAnchor.constraintEqualToConstant(size),
                disc.centerXAnchor.constraintEqualToAnchor(thumbnail.centerXAnchor),
                disc.centerYAnchor.constraintEqualToAnchor(thumbnail.centerYAnchor),
            ),
        )
    }
}

private class SheetTextDelegate(
    private val onChange: (String) -> Unit,
    private val onEditing: (Boolean) -> Unit,
) : NSObject(), UITextViewDelegateProtocol {
    override fun textViewDidChange(textView: UITextView) = onChange(textView.text)
    override fun textViewDidBeginEditing(textView: UITextView) = onEditing(true)
    override fun textViewDidEndEditing(textView: UITextView) = onEditing(false)
}

private class MeasuredHeight {
    var value = 0.0
}

private const val COMPACT_DETENT = "io.snapbug.annotation.reportSheet.compact"
private const val SHEET_MAX_FRACTION = 0.65
private const val THUMB_WIDTH = 76.0
private const val THUMB_HEIGHT = 124.0
private const val TEXT_MIN_HEIGHT = 92.0
private const val TEXT_MAX_HEIGHT = 156.0
private const val TOP_INSET = 24.0
private const val BOTTOM_INSET = 16.0
private const val CONTROL_HEIGHT = 48.0

/** Custom detents are iOS 16+; the SDK supports iOS 15, where the compact detent is `medium`. */
private val customDetentsAvailable: Boolean by lazy {
    (UIDevice.currentDevice.systemVersion.substringBefore('.').toIntOrNull() ?: 0) >= 16
}

private fun compactDetentId(): String? =
    if (customDetentsAvailable) COMPACT_DETENT else UISheetPresentationControllerDetentIdentifierMedium

private fun largeDetentId(): String? = UISheetPresentationControllerDetentIdentifierLarge

/**
  * [ReportSheetColors] as UIKit colors, plus the derived tones: the neutral tonal fill of
  * secondary buttons and the accent tint of "Connect". [ReportSheetColors.Dark] gives the graphite
  * palette (card #131416, text #E9E9EB, secondary #A3A5AC, accent #8A74EE).
 */
private class SheetPalette(c: ReportSheetColors) {
    val isDark = c.isDark
    val card = c.surface.ui()
    val text = c.onSurface.ui()
    val textSecondary = c.mutedText.ui()
    val outline = c.outline.ui()
    val accent = c.accent.ui()
    val onAccent = c.onAccent.ui()
    val accentText = c.accentText.ui()
    val field = c.fieldBackground.ui()
    val error = c.danger.ui()
    val onError = c.onDanger.ui()
    val tonal: UIColor = text.colorWithAlphaComponent(if (isDark) 0.07 else 0.05)
    val accentTonal: UIColor = accent.colorWithAlphaComponent(if (isDark) 0.16 else 0.10)
    val ok = (if (isDark) 0xFF74C4A0L else 0xFF1E8A5AL).ui()
}

internal fun Long.ui(): UIColor = UIColor.colorWithRed(
    red = ((this shr 16) and 0xFF) / 255.0,
    green = ((this shr 8) and 0xFF) / 255.0,
    blue = (this and 0xFF) / 255.0,
    alpha = ((this shr 24) and 0xFF) / 255.0,
)

private fun symbol(name: String, pointSize: Double): UIImage? =
    UIImage.systemImageNamed(name, withConfiguration = UIImageSymbolConfiguration.configurationWithPointSize(pointSize))

private fun primaryButton(title: String?, colors: SheetPalette): UIButtonConfiguration =
    UIButtonConfiguration.filledButtonConfiguration().apply {
        baseBackgroundColor = colors.accent
        baseForegroundColor = colors.onAccent
        cornerStyle = UIButtonConfigurationCornerStyleCapsule
        setTitle(title)
    }
