@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.internal

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import io.snapbug.annotation.Annotation
import io.snapbug.annotation.AnnotationColorScheme
import io.snapbug.annotation.VoiceClaim
import io.snapbug.annotation.badgeDigitArgb
import io.snapbug.annotation.display
import io.snapbug.annotation.editableLabel
import io.snapbug.annotation.markBadgeAnchor
import io.snapbug.annotation.markNumberAt
import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.annotation.supportsLabel
import io.snapbug.sdk.debugfeedback.annotation.DebugFeedbackAnnotationStrings
import io.snapbug.sdk.debugfeedback.consent.ConsentSelectionMapper
import io.snapbug.reportpackage.ReportType
import io.snapbug.sdk.debugfeedback.reports.reportAutopilot
import io.snapbug.sdk.debugfeedback.reports.reportProjectChoice
import io.snapbug.sdk.debugfeedback.reports.reportTypeChoice
import io.snapbug.tokens.SnapbugAnnotationColors
import io.snapbug.tokens.SnapbugColors
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGAffineTransformMakeRotation
import platform.CoreGraphics.CGAffineTransformMakeTranslation
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSAttributedString
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSValue
import platform.Foundation.create
import platform.QuartzCore.CALayer
import platform.QuartzCore.CAShapeLayer
import platform.QuartzCore.CATextLayer
import platform.QuartzCore.kCAAlignmentCenter
import platform.QuartzCore.kCALineJoinRound
import platform.QuartzCore.kCALayerMaxXMinYCorner
import platform.QuartzCore.kCALayerMinXMinYCorner
import platform.UIKit.*
import platform.darwin.NSObjectProtocol
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Report text: what the person wrote, then the mark comments "#N: text", N being the number from
 * the badge on the screenshot, as on Android. Shared by the editor's "Send" and the report sheet.
 */
internal fun annotationReportDescription(userText: String, annotations: List<Annotation>): String =
    io.snapbug.sdk.debugfeedback.annotation.reportDescriptionWithMarkComments(userText, annotations)

/** Readable per-category label for the report data switches (mirrors Android's `reportDataCategoryLabel`). */
private fun reportDataCategoryLabel(category: ReportDataCategory): String = when (category) {
    ReportDataCategory.SCREENSHOT -> Strings.categoryScreenshot
    ReportDataCategory.ANALYTICS -> Strings.categoryAnalytics
    ReportDataCategory.CRASH -> Strings.categoryCrash
    ReportDataCategory.LOGS -> Strings.categoryLogs
    ReportDataCategory.NETWORK_BODIES -> Strings.categoryNetwork
    ReportDataCategory.SHARED_PREFS -> Strings.categoryPrefs
}

/**
 * Markup editor opened from the report sheet: the marks, per-mark voice and text belong to
 * the sheet; [onDone] ("Done") returns the marks, the text and the report data selection. The voice
 * [voice] belongs to the sheet and outlives the editor: its clips go into the report on the sheet's Send,
 * while the editor's ✕ rolls back this edit's clips together with its marks.
 */
internal class SheetEditing(
    val voice: AnnotationVoice,
    val annotations: List<Annotation>,
    val description: String,
    val doneLabel: String,
    val onDone: (annotations: List<Annotation>, description: String, checks: Map<ReportDataCategory, Boolean>) -> Unit,
)

/** Once-per-install flag for the "draw an arrow" coaching overlay. */
private const val HINT_SHOWN_KEY = "snapbug.annotation.hintShown"

/** Shorter than this is an accidental touch, not an arrow (like `MIN_DRAG_DISTANCE` of the shared screen). */
private const val MIN_DRAG_POINTS = 20.0

/** Arrow touch radius: select it or drag the selected one. */
private const val ARROW_TAP_POINTS = 24.0

/** Radius of the mark number circle, in points. */
private const val BADGE_POINTS = 11.0

// An arrow on the canvas matches the shared Android screen (`drawAnnotationMapped`): a white halo
// (2× the width, 3.5× when selected) under a red shaft and a filled head.
private const val STROKE_POINTS = 3.0
private const val HEAD_POINTS = 14.0
private const val HEAD_ANGLE = PI / 6.4
private const val HALO_RATIO = 2.0
private const val SELECTED_HALO_RATIO = 3.5

private const val CHIP_SIZE = 44.0
private const val ICON_CHIP_HEIGHT = 36.0
private const val ICON_CHIP_WIDTH = 44.0
private const val CTA_HEIGHT = 44.0
private const val AUTOPILOT_HEIGHT = 54.0
private const val REPORT_TYPE_HEIGHT = 32.0
private const val REPORT_TYPE_CONTROL_WIDTH = 200.0
private const val CARD_RADIUS = 10.0

private fun Color.ui(): UIColor = argbToUIColor(toArgb())

/** UIKit colors of the shared screen scheme ([AnnotationColorScheme]): the same values as on Android. */
private class EditorPalette(scheme: AnnotationColorScheme) {
    val background = scheme.background.ui()
    val surface = scheme.surface.ui()
    val surfaceVariant = scheme.surfaceVariant.ui()
    val outline = scheme.outline.ui()
    val selection = scheme.selectionHighlight.ui()
    val onSurface = scheme.onSurface.ui()
    val onSurfaceVariant = scheme.onSurfaceVariant.ui()
    val accent = scheme.accent.ui()
    val activeTool = scheme.activeTool.ui()
    val onActiveTool = scheme.onActiveTool.ui()
    val error = scheme.error.ui()
    val ctaFill = scheme.ctaFill.ui()
    val onCta = scheme.onCta.ui()
    val aiFill = scheme.aiAccent.ui()
    val onAi = scheme.onAiAccent.ui()
    /** The "Report data" sheet: `surfaceContainerHigh`, as on Android. */
    val sheet = SnapbugColors.surfaceContainerHigh.ui()
    val mark = SnapbugAnnotationColors.mark.ui()
    val markArgb = SnapbugAnnotationColors.mark.toArgb()
    val halo = SnapbugAnnotationColors.markHalo.ui()
}

private fun symbol(name: String, pointSize: Double = 18.0): UIImage? =
    UIImage.systemImageNamed(
        name,
        withConfiguration = UIImageSymbolConfiguration.configurationWithPointSize(pointSize, weight = UIImageSymbolWeightMedium),
    )

/**
 * iOS markup editor, the twin of the shared Android Compose screen (`AnnotationScreen` of module
 * `:annotation` + the SDK wrapper); Android is the reference:
 *
 * - graphite [AnnotationColorScheme] (default [AnnotationColorScheme.dark]; the sheet passes
 *   `editorColors()` of its theme: host accent on "Done", toggles and the Ask AI label);
 * - ✕ at the top, "undo" and ⋮ on the right (one item "Report data · N" -> sheet with toggles);
 * - one tool, the arrow, one color, red `annotation.mark` with a white halo; no tool
 *   row, no palette, no comment popup dialog;
 * - under the screenshot "Marks (N)": cards "#N Arrow" with ✕ and an inline "Comment
 *   (optional)" field; touching an arrow selects its card, the selected arrow can be dragged;
 * - below: mic (per-mark voice) on the left, video on the right; "Autopilot"; Ask AI (tonal
 *   graphite pill) + "Done"/"Send" (accent fill).
 */
internal class AnnotationViewController(
    private val screenshotImage: UIImage,
    initialChecks: Map<ReportDataCategory, Boolean> = emptyMap(),
    private val showConsentSection: Boolean = true,
    private val onSend: (annotations: List<Annotation>, canvasWidth: Float, canvasHeight: Float, description: String, consentCategories: List<String>, voiceClipPaths: List<String>) -> Unit,
    private val onDismiss: () -> Unit,
    /** Ask AI paired with the main button; `null` means it's absent (video frames). */
    private val onAskAi: ((annotations: List<Annotation>) -> Unit)? = null,
    /** The screen opens with voice recording already running and the mic button (parity with Android). */
    voiceEnabled: Boolean = false,
    /** Opened from the report sheet: marks, voice and description are its own; "Done" instead of "Send". */
    private val fromSheet: SheetEditing? = null,
    /**
     * Description field at the bottom. Absent when opened from the sheet: the description is written in the sheet, the editor
     * has marks, their comments ("#N: …") and voice; video frames have nowhere to store a description.
     */
    private val showDescription: Boolean = fromSheet == null,
    /** Colors: graphite of the shared screen; the sheet passes `editorColors()` of its theme (host accent). */
    colors: AnnotationColorScheme = AnnotationColorScheme.dark(),
    /** Video button right of the mic: record a video instead of a screenshot. `null` means it's absent. */
    private val onRecordVideo: (() -> Unit)? = null,
) : UIViewController(nibName = null, bundle = null) {

    private val palette = EditorPalette(colors)

    private val voice: AnnotationVoice? = fromSheet?.voice ?: if (voiceEnabled) AnnotationVoice() else null

    // Per-category consent state, seeded from the resolved policy; mutated by the switches.
    private val categoryChecks = mutableMapOf<ReportDataCategory, Boolean>().apply { putAll(initialChecks) }

    private var annotations = fromSheet?.annotations.orEmpty().toMutableList()
    private var selectedIndex = -1

    // One-finger gesture: a new arrow or moving the selected one.
    private var dragStart: Pair<Double, Double>? = null
    private var dragEnd: Pair<Double, Double>? = null
    private var movingSelected = false

    private var viewScale = 1.0
    private var viewOffsetX = 0.0
    private var viewOffsetY = 0.0
    private var lastPinchScale = 1.0

    private val buttonActions = mutableMapOf<Long, () -> Unit>()

    /** The view's role in a card/sheet ("delete", "comment", "panel"…), for layout in [layoutCards]. */
    private val roles = mutableMapOf<Any?, String>()
    private var nextTag = 100L
    private val cardTags = mutableListOf<Long>()

    private lateinit var canvasContainer: UIView
    private lateinit var imageView: UIImageView
    private lateinit var drawingView: UIView
    private val marksLayer = CALayer()
    private val previewLayer = CALayer()

    private lateinit var closeButton: UIButton
    private lateinit var undoButton: UIButton
    private var moreButton: UIButton? = null

    private lateinit var listHeader: UILabel
    private lateinit var listScroll: UIScrollView
    private val commentFields = mutableMapOf<Long, Int>()

    private var micButton: UIButton? = null
    private var videoButton: UIButton? = null
    private var audioLabel: UILabel? = null
    private var descriptionField: UITextField? = null
    private lateinit var reportTypeTitle: UILabel
    private lateinit var reportTypeControl: UISegmentedControl
    private lateinit var autopilotTitle: UILabel
    private lateinit var autopilotHint: UILabel
    private lateinit var autopilotSwitch: UISwitch
    private var askAiButton: UIButton? = null
    private lateinit var primaryButton: UIButton

    private var reportDataOverlay: UIView? = null
    private var hintOverlay: UIView? = null

    private var keyboardObserver: NSObjectProtocol? = null
    private var activeField: UITextField? = null
    private var laidOutCanvasSize: Pair<Double, Double>? = null

    /** The screen window is removed from outside (sending, hiding the overlay): don't drop a running recording. */
    fun releaseVoice() {
        // The sheet's voice outlives the editor: its clips go into the report from the sheet.
        if (fromSheet == null) voice?.release() else voice?.stop()
    }

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = palette.background
        // Dark keyboard and ⋮ menu on graphite, whatever the system setting.
        overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark

        setupTopBar()
        setupCanvas()
        setupAnnotationList()
        setupBottomBar()
        voice?.let { v ->
            v.accent = palette.accent
            view.addSubview(v.overlay)
            v.currentAnnotations = { annotations.toList() }
            v.onRecordingChanged = { recording -> onVoiceChanged(recording) }
        }
        onVoiceChanged(voice?.isRecording == true)
        showFirstTimeHintIfNeeded()
        if (fromSheet == null) {
            voice?.startAuto()
        } else {
            // From the sheet, recording doesn't start by itself (the sheet has its own mic, as on Android).
            descriptionField?.text = fromSheet.description
        }
        refreshAnnotationList()
    }

    /** Graphite is always dark, so light status bar icons. */
    override fun preferredStatusBarStyle(): UIStatusBarStyle = UIStatusBarStyleLightContent

    override fun viewWillAppear(animated: Boolean) {
        super.viewWillAppear(animated)
        if (keyboardObserver == null) {
            keyboardObserver = NSNotificationCenter.defaultCenter.addObserverForName(
                name = UIKeyboardWillChangeFrameNotification,
                `object` = null,
                queue = NSOperationQueue.mainQueue,
            ) { note ->
                val frame = note?.userInfo?.get(UIKeyboardFrameEndUserInfoKey) as? NSValue
                val keyboardTop = frame?.CGRectValue()?.useContents { origin.y } ?: return@addObserverForName
                avoidKeyboard(keyboardTop)
            }
        }
    }

    override fun viewWillDisappear(animated: Boolean) {
        super.viewWillDisappear(animated)
        keyboardObserver?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        keyboardObserver = null
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        applyLayout()
    }

    private val hasChipRow: Boolean get() = voice != null || onRecordVideo != null || showDescription

    /**
     * Top to bottom, like the shared screen's Column: panel (✕ · undo ⋮), screenshot, "Marks (N)"
     * (screenshot 0.65 / list 0.35 when there are marks), mic-video row, "Autopilot", the
     * Ask AI + "Done" pair. Paddings are the same dp as on Android, in points.
     */
    private fun applyLayout() {
        val vw = view.bounds.useContents { size.width }
        val vh = view.bounds.useContents { size.height }
        val safeTop = view.safeAreaInsets.useContents { top }
        val safeBottom = view.safeAreaInsets.useContents { bottom }

        // Top bar: padding 16 / 12.
        val barY = safeTop + 12.0
        closeButton.setFrame(CGRectMake(16.0, barY, CHIP_SIZE, CHIP_SIZE))
        val more = moreButton
        var right = vw - 16.0
        if (more != null) {
            more.setFrame(CGRectMake(right - 32.0, barY, 32.0, CHIP_SIZE))
            right -= 32.0 + 8.0
        }
        undoButton.setFrame(CGRectMake(right - CHIP_SIZE, barY, CHIP_SIZE, CHIP_SIZE))
        val contentTop = barY + CHIP_SIZE + 12.0

        // Bottom-up: CTA row (padding bottom 12), Autopilot (bottom 8), report type (bottom 8), chip row (vertical 8).
        val ctaY = vh - safeBottom - 12.0 - CTA_HEIGHT
        val autopilotY = ctaY - 8.0 - AUTOPILOT_HEIGHT
        val reportTypeY = autopilotY - 8.0 - REPORT_TYPE_HEIGHT
        val chipRowY = reportTypeY - 8.0 - ICON_CHIP_HEIGHT
        val contentBottom = if (hasChipRow) chipRowY - 8.0 else reportTypeY

        val avail = contentBottom - contentTop
        val hasMarks = annotations.isNotEmpty()
        val canvasBlock = if (hasMarks) avail * 0.65 else avail
        // Canvas card: padding 16 / 8, radius 18.
        val canvasW = vw - 32.0
        val canvasH = maxOf(80.0, canvasBlock - 16.0)
        canvasContainer.setFrame(CGRectMake(16.0, contentTop + 8.0, canvasW, canvasH))
        val inner = CGRectMake(0.0, 0.0, canvasW, canvasH)
        imageView.setFrame(inner)
        drawingView.setFrame(inner)
        applyCanvasTransform()
        voice?.layoutOverlay(canvasContainer.frame)

        val listTop = contentTop + canvasBlock
        listHeader.setHidden(!hasMarks)
        listScroll.setHidden(!hasMarks)
        listHeader.setFrame(CGRectMake(16.0, listTop + 4.0, vw - 32.0, 24.0))
        listScroll.setFrame(CGRectMake(0.0, listTop + 28.0, vw, maxOf(0.0, contentBottom - listTop - 28.0)))
        layoutCards(vw)

        // Chip row: mic left, video right; between them the description (if any) or the audio label.
        val mic = micButton
        val video = videoButton
        var leftX = 16.0
        if (mic != null) {
            mic.setFrame(CGRectMake(leftX, chipRowY, ICON_CHIP_WIDTH, ICON_CHIP_HEIGHT))
            leftX += ICON_CHIP_WIDTH + 8.0
        }
        var rightX = vw - 16.0
        if (video != null) {
            video.setFrame(CGRectMake(rightX - ICON_CHIP_WIDTH, chipRowY, ICON_CHIP_WIDTH, ICON_CHIP_HEIGHT))
            rightX -= ICON_CHIP_WIDTH + 8.0
        }
        descriptionField?.setFrame(CGRectMake(leftX, chipRowY - 4.0, rightX - leftX, ICON_CHIP_HEIGHT + 8.0))
        audioLabel?.setFrame(CGRectMake(leftX, chipRowY, maxOf(0.0, rightX - leftX), ICON_CHIP_HEIGHT))

        // Report type: title on the left, segmented control on the right.
        reportTypeTitle.setFrame(CGRectMake(16.0, reportTypeY, vw - 32.0 - REPORT_TYPE_CONTROL_WIDTH - 12.0, REPORT_TYPE_HEIGHT))
        reportTypeControl.setFrame(CGRectMake(vw - 16.0 - REPORT_TYPE_CONTROL_WIDTH, reportTypeY, REPORT_TYPE_CONTROL_WIDTH, REPORT_TYPE_HEIGHT))

        // Autopilot: title 14 + hint 12 (up to two lines), switch on the right.
        val switchW = 51.0
        val textW = vw - 32.0 - switchW - 12.0
        autopilotTitle.setFrame(CGRectMake(16.0, autopilotY, textW, 20.0))
        autopilotHint.setFrame(CGRectMake(16.0, autopilotY + 20.0, textW, AUTOPILOT_HEIGHT - 20.0))
        autopilotSwitch.setFrame(CGRectMake(vw - 16.0 - switchW, autopilotY + (AUTOPILOT_HEIGHT - 31.0) / 2.0, switchW, 31.0))

        // CTA pair: equal weights, gap 12; without Ask AI the main button takes the whole row.
        val ask = askAiButton
        if (ask != null) {
            val w = (vw - 32.0 - 12.0) / 2.0
            ask.setFrame(CGRectMake(16.0, ctaY, w, CTA_HEIGHT))
            primaryButton.setFrame(CGRectMake(16.0 + w + 12.0, ctaY, w, CTA_HEIGHT))
        } else {
            primaryButton.setFrame(CGRectMake(16.0, ctaY, vw - 32.0, CTA_HEIGHT))
        }

        reportDataOverlay?.let { layoutReportData(it) }
        hintOverlay?.setFrame(view.bounds)

        // The canvas changed size (list appeared, rotation): marks are recomputed into new points.
        val size = canvasW to canvasH
        if (laidOutCanvasSize != size) {
            laidOutCanvasSize = size
            redrawCanvas()
        }
    }

    private fun setupTopBar() {
        closeButton = chipButton(symbol("xmark", 16.0), Strings.menuClose) {
            releaseVoice()
            onDismiss()
        }
        view.addSubview(closeButton)
        undoButton = chipButton(symbol("arrow.uturn.backward", 16.0), Strings.a11yUndo) {
            if (annotations.isNotEmpty()) {
                annotations.removeAt(annotations.lastIndex)
                if (selectedIndex >= annotations.size) selectedIndex = -1
                marksChanged()
            }
        }
        view.addSubview(undoButton)
        if (showConsentSection) {
            val more = UIButton.buttonWithType(UIButtonTypeSystem)
            // ⋮ as on Android: SF "ellipsis" rotated by 90° (there is no vertical symbol).
            // Own UIImageView: a UIKit button's imageView re-lays it out and resets its transform.
            val dots = UIImageView(image = symbol("ellipsis", 18.0)).apply {
                tintColor = palette.onSurfaceVariant
                contentMode = UIViewContentMode.UIViewContentModeCenter
                setUserInteractionEnabled(false)
                setFrame(CGRectMake(0.0, 0.0, 32.0, CHIP_SIZE))
                autoresizingMask = UIViewAutoresizingFlexibleLeftMargin or UIViewAutoresizingFlexibleRightMargin or
                    UIViewAutoresizingFlexibleTopMargin or UIViewAutoresizingFlexibleBottomMargin
                setTransform(CGAffineTransformMakeRotation(PI / 2))
            }
            more.addSubview(dots)
            more.accessibilityLabel = Strings.a11yMore
            more.showsMenuAsPrimaryAction = true
            view.addSubview(more)
            moreButton = more
            refreshMoreMenu()
        }
    }

    /** ⋮: one item "Report data · N", like the Android DropdownMenu; N is recomputed. */
    private fun refreshMoreMenu() {
        val more = moreButton ?: return
        val item = UIAction.actionWithTitle(
            title = "${Strings.reportDataTitle} · ${categoryChecks.count { it.value }}",
            image = null,
            identifier = null,
        ) { _ -> showReportData() }
        more.menu = UIMenu.menuWithTitle(title = "", children = listOf(item))
    }

    /** Square "chip" of the shared screen (`ToolChip`): surface background, outline border, radius 10. */
    private fun chipButton(image: UIImage?, a11y: String, action: () -> Unit): UIButton {
        val btn = UIButton.buttonWithType(UIButtonTypeSystem)
        btn.setImage(image, forState = UIControlStateNormal)
        btn.tintColor = palette.onSurface
        btn.backgroundColor = palette.surface
        btn.layer.cornerRadius = CARD_RADIUS
        btn.layer.borderWidth = 1.0
        btn.layer.borderColor = palette.outline.CGColor
        btn.accessibilityLabel = a11y
        bind(btn, action)
        return btn
    }

    private fun bind(btn: UIButton, action: () -> Unit): Long {
        val tag = nextTag++
        btn.tag = tag
        buttonActions[tag] = action
        btn.addTarget(this, NSSelectorFromString("buttonTapped:"), UIControlEventTouchUpInside)
        return tag
    }

    @ObjCAction
    fun buttonTapped(sender: UIButton) {
        buttonActions[sender.tag]?.invoke()
    }

    private fun setupCanvas() {
        // Screenshot card: surfaceVariant fill, 18pt radius, outline; the screenshot letterboxes inside.
        canvasContainer = UIView().apply {
            backgroundColor = palette.surfaceVariant
            clipsToBounds = true
            layer.cornerRadius = 18.0
            layer.borderWidth = 1.0
            layer.borderColor = palette.outline.CGColor
        }
        view.addSubview(canvasContainer)
        imageView = UIImageView().apply {
            image = screenshotImage
            contentMode = UIViewContentMode.UIViewContentModeScaleAspectFit
        }
        canvasContainer.addSubview(imageView)
        drawingView = UIView().apply {
            backgroundColor = UIColor.clearColor
            setUserInteractionEnabled(true)
        }
        drawingView.layer.addSublayer(marksLayer)
        drawingView.layer.addSublayer(previewLayer)
        canvasContainer.addSubview(drawingView)

        val pan = UIPanGestureRecognizer(target = this, action = NSSelectorFromString("handleDrawPan:"))
        pan.maximumNumberOfTouches = 1u
        drawingView.addGestureRecognizer(pan)
        drawingView.addGestureRecognizer(UITapGestureRecognizer(target = this, action = NSSelectorFromString("handleTap:")))
        canvasContainer.addGestureRecognizer(UIPinchGestureRecognizer(target = this, action = NSSelectorFromString("handlePinch:")))
        val twoPan = UIPanGestureRecognizer(target = this, action = NSSelectorFromString("handleTwoFingerPan:"))
        twoPan.minimumNumberOfTouches = 2u
        twoPan.maximumNumberOfTouches = 2u
        canvasContainer.addGestureRecognizer(twoPan)
    }

    /** ContentScale.Fit between the canvas (points) and screenshot pixels. */
    private class ImageMapping(val fitScale: Double, val offsetX: Double, val offsetY: Double) {
        fun toImageX(x: Double): Float = ((x - offsetX) / fitScale).toFloat()
        fun toImageY(y: Double): Float = ((y - offsetY) / fitScale).toFloat()
        fun toCanvasX(x: Float): Double = x.toDouble() * fitScale + offsetX
        fun toCanvasY(y: Float): Double = y.toDouble() * fitScale + offsetY
    }

    private fun computeImageMapping(): ImageMapping? {
        val drawW = drawingView.bounds.useContents { size.width }
        val drawH = drawingView.bounds.useContents { size.height }
        if (drawW <= 0.0 || drawH <= 0.0) return null
        val imgW = screenshotImage.size.useContents { width }
        val imgH = screenshotImage.size.useContents { height }
        if (imgW <= 0.0 || imgH <= 0.0) return null
        val fitScale = min(drawW / imgW, drawH / imgH)
        return ImageMapping(fitScale, (drawW - imgW * fitScale) / 2.0, (drawH - imgH * fitScale) / 2.0)
    }

    @ObjCAction
    fun handlePinch(gesture: UIPinchGestureRecognizer) {
        when (gesture.state) {
            UIGestureRecognizerStateBegan -> {
                lastPinchScale = viewScale
                cancelDrag()
            }
            UIGestureRecognizerStateChanged -> {
                viewScale = (lastPinchScale * gesture.scale).coerceIn(0.5, 5.0)
                applyCanvasTransform()
            }
            else -> {}
        }
    }

    @ObjCAction
    fun handleTwoFingerPan(gesture: UIPanGestureRecognizer) {
        if (gesture.state != UIGestureRecognizerStateChanged) return
        val translation = gesture.translationInView(canvasContainer)
        viewOffsetX += translation.useContents { x }
        viewOffsetY += translation.useContents { y }
        gesture.setTranslation(CGPointMake(0.0, 0.0), inView = canvasContainer)
        applyCanvasTransform()
        cancelDrag()
    }

    private fun applyCanvasTransform() {
        val scale = platform.CoreGraphics.CGAffineTransformMakeScale(viewScale, viewScale)
        val transform = platform.CoreGraphics.CGAffineTransformTranslate(scale, viewOffsetX / viewScale, viewOffsetY / viewScale)
        imageView.setTransform(transform)
        drawingView.setTransform(transform)
    }

    private fun cancelDrag() {
        dragStart = null
        dragEnd = null
        movingSelected = false
        drawPreview()
    }

    /** Index of the arrow under the touch (top to bottom), else -1, like `findAnnotationAtTap`. */
    private fun arrowAt(x: Double, y: Double): Int {
        val mapping = computeImageMapping() ?: return -1
        for (i in annotations.indices.reversed()) {
            val a = annotations[i] as? Annotation.Arrow ?: continue
            val d = distanceToSegment(
                x, y,
                mapping.toCanvasX(a.fromX), mapping.toCanvasY(a.fromY),
                mapping.toCanvasX(a.toX), mapping.toCanvasY(a.toY),
            )
            if (d < ARROW_TAP_POINTS / viewScale.coerceAtLeast(1.0)) return i
        }
        return -1
    }

    @ObjCAction
    fun handleTap(gesture: UITapGestureRecognizer) {
        view.endEditing(true)
        val p = gesture.locationInView(drawingView)
        val idx = arrowAt(p.useContents { x }, p.useContents { y })
        if (idx != selectedIndex) {
            selectedIndex = idx
            redrawCanvas()
            refreshAnnotationList()
            scrollToSelected()
        }
    }

    @ObjCAction
    fun handleDrawPan(gesture: UIPanGestureRecognizer) {
        val p = gesture.locationInView(drawingView)
        val x = p.useContents { this.x }
        val y = p.useContents { this.y }
        when (gesture.state) {
            UIGestureRecognizerStateBegan -> {
                view.endEditing(true)
                // Recognition starts after a few points of movement: the gesture began where the
                // finger first touched, not where the recognizer fired.
                val t = gesture.translationInView(drawingView)
                val sx = x - t.useContents { this.x }
                val sy = y - t.useContents { this.y }
                val sel = selectedIndex
                if (sel in annotations.indices && arrowAt(sx, sy) == sel) {
                    movingSelected = true
                    dragStart = x to y
                } else {
                    if (selectedIndex != -1) {
                        selectedIndex = -1
                        redrawCanvas()
                        refreshAnnotationList()
                    }
                    movingSelected = false
                    dragStart = sx to sy
                    dragEnd = x to y
                    drawPreview()
                }
            }
            UIGestureRecognizerStateChanged -> {
                val start = dragStart ?: return
                if (movingSelected) {
                    val mapping = computeImageMapping() ?: return
                    val a = annotations.getOrNull(selectedIndex) as? Annotation.Arrow ?: return
                    val dx = ((x - start.first) / mapping.fitScale).toFloat()
                    val dy = ((y - start.second) / mapping.fitScale).toFloat()
                    annotations[selectedIndex] = a.copy(
                        fromX = a.fromX + dx, fromY = a.fromY + dy,
                        toX = a.toX + dx, toY = a.toY + dy,
                    )
                    dragStart = x to y
                    redrawCanvas()
                } else {
                    dragEnd = x to y
                    drawPreview()
                }
            }
            UIGestureRecognizerStateEnded -> {
                val start = dragStart
                if (!movingSelected && start != null) {
                    val dist = sqrt((x - start.first) * (x - start.first) + (y - start.second) * (y - start.second))
                    val mapping = computeImageMapping()
                    if (dist >= MIN_DRAG_POINTS && mapping != null) {
                        val claim = voice?.claim(annotations) ?: VoiceClaim.NotRecording
                        if (claim != VoiceClaim.Rejected) {
                            // One tool, one color: a red arrow, comment typed later in its card.
                            annotations.add(
                                Annotation.Arrow(
                                    mapping.toImageX(start.first), mapping.toImageY(start.second),
                                    mapping.toImageX(x), mapping.toImageY(y),
                                    label = null,
                                    colorArgb = palette.markArgb,
                                    voiceClip = (claim as? VoiceClaim.Clip)?.clip,
                                ),
                            )
                            cancelDrag()
                            marksChanged()
                            return
                        }
                    }
                }
                cancelDrag()
            }
            UIGestureRecognizerStateCancelled, UIGestureRecognizerStateFailed -> cancelDrag()
            else -> {}
        }
    }

    /** Mark count changed: list, layout (0.65/0.35), canvas, voice target. */
    private fun marksChanged() {
        refreshAnnotationList()
        view.setNeedsLayout()
        view.layoutIfNeeded()
        redrawCanvas()
    }

    private fun drawPreview() {
        previewLayer.setSublayers(null)
        val start = dragStart ?: return
        val end = dragEnd ?: return
        if (movingSelected) return
        addArrowLayers(
            previewLayer, start.first, start.second, end.first, end.second,
            color = palette.mark.colorWithAlphaComponent(0.5),
            halo = palette.halo.colorWithAlphaComponent(0.5),
            haloRatio = HALO_RATIO,
        )
    }

    private fun redrawCanvas() {
        marksLayer.setSublayers(null)
        val mapping = computeImageMapping()
        if (mapping != null) {
            annotations.forEachIndexed { index, annotation ->
                val color = annotationColor(annotation)
                when (annotation) {
                    is Annotation.Arrow -> addArrowLayers(
                        marksLayer,
                        mapping.toCanvasX(annotation.fromX), mapping.toCanvasY(annotation.fromY),
                        mapping.toCanvasX(annotation.toX), mapping.toCanvasY(annotation.toY),
                        color = color,
                        halo = palette.halo,
                        haloRatio = if (index == selectedIndex) SELECTED_HALO_RATIO else HALO_RATIO,
                    )
                    is Annotation.Rect -> {
                        val cx = mapping.toCanvasX(annotation.x)
                        val cy = mapping.toCanvasY(annotation.y)
                        val r = CGRectMake(cx, cy, mapping.toCanvasX(annotation.x + annotation.width) - cx, mapping.toCanvasY(annotation.y + annotation.height) - cy)
                        marksLayer.addSublayer(CAShapeLayer().apply {
                            path = UIBezierPath.bezierPathWithRect(r).CGPath
                            strokeColor = color.CGColor
                            fillColor = null
                            lineWidth = STROKE_POINTS
                        })
                    }
                    is Annotation.Blur -> {
                        val cx = mapping.toCanvasX(annotation.x)
                        val cy = mapping.toCanvasY(annotation.y)
                        val r = CGRectMake(cx, cy, mapping.toCanvasX(annotation.x + annotation.width) - cx, mapping.toCanvasY(annotation.y + annotation.height) - cy)
                        marksLayer.addSublayer(CAShapeLayer().apply {
                            path = UIBezierPath.bezierPathWithRect(r).CGPath
                            fillColor = UIColor.grayColor.colorWithAlphaComponent(0.5).CGColor
                        })
                    }
                    is Annotation.TextLabel -> {
                        val cx = mapping.toCanvasX(annotation.x)
                        val cy = mapping.toCanvasY(annotation.y)
                        marksLayer.addSublayer(CATextLayer().apply {
                            string = annotation.text
                            fontSize = 16.0
                            foregroundColor = UIColor.whiteColor.CGColor
                            backgroundColor = UIColor.blackColor.colorWithAlphaComponent(0.8).CGColor
                            cornerRadius = 4.0
                            frame = CGRectMake(cx, cy - 20.0, annotation.text.length * 10.0, 24.0)
                            contentsScale = UIScreen.mainScreen.scale
                        })
                    }
                }
            }
            // Numbered badges — only arrows and rects carry one (as on Android).
            annotations.forEachIndexed { index, annotation ->
                val number = markNumberAt(annotations, index) ?: return@forEachIndexed
                val (ax, ay) = markBadgeAnchor(annotation) ?: return@forEachIndexed
                val cx = mapping.toCanvasX(ax)
                val cy = mapping.toCanvasY(ay)
                val fillArgb = annotation.colorArgb.takeIf { it != 0 } ?: palette.markArgb
                marksLayer.addSublayer(CAShapeLayer().apply {
                    path = UIBezierPath.bezierPathWithOvalInRect(
                        CGRectMake(cx - BADGE_POINTS, cy - BADGE_POINTS, BADGE_POINTS * 2, BADGE_POINTS * 2),
                    ).CGPath
                    fillColor = argbToUIColor(fillArgb).CGColor
                })
                marksLayer.addSublayer(CATextLayer().apply {
                    string = number.toString()
                    fontSize = 13.0
                    foregroundColor = argbToUIColor(badgeDigitArgb(fillArgb)).CGColor
                    alignmentMode = kCAAlignmentCenter
                    contentsScale = UIScreen.mainScreen.scale
                    frame = CGRectMake(cx - BADGE_POINTS, cy - 8.0, BADGE_POINTS * 2, 16.0)
                })
            }
        }
        voice?.updateTarget(annotations)
    }

    private fun annotationColor(annotation: Annotation): UIColor =
        if (annotation.colorArgb != 0) argbToUIColor(annotation.colorArgb) else palette.mark

    /** Shared screen arrow: halo (shaft + head outline), then the shaft and the filled head. */
    private fun addArrowLayers(
        target: CALayer,
        fromX: Double, fromY: Double, toX: Double, toY: Double,
        color: UIColor,
        halo: UIColor,
        haloRatio: Double,
    ) {
        val angle = atan2(toY - fromY, toX - fromX)
        val head = UIBezierPath().apply {
            moveToPoint(CGPointMake(toX, toY))
            addLineToPoint(CGPointMake(toX - HEAD_POINTS * cos(angle - HEAD_ANGLE), toY - HEAD_POINTS * sin(angle - HEAD_ANGLE)))
            addLineToPoint(CGPointMake(toX - HEAD_POINTS * cos(angle + HEAD_ANGLE), toY - HEAD_POINTS * sin(angle + HEAD_ANGLE)))
            closePath()
        }
        val shaft = UIBezierPath().apply {
            moveToPoint(CGPointMake(fromX, fromY))
            addLineToPoint(CGPointMake(toX, toY))
        }
        target.addSublayer(CAShapeLayer().apply {
            path = shaft.CGPath
            strokeColor = halo.CGColor
            lineWidth = STROKE_POINTS * haloRatio
            fillColor = null
        })
        target.addSublayer(CAShapeLayer().apply {
            path = head.CGPath
            strokeColor = halo.CGColor
            fillColor = halo.CGColor
            lineWidth = STROKE_POINTS * haloRatio - STROKE_POINTS
            lineJoin = kCALineJoinRound
        })
        target.addSublayer(CAShapeLayer().apply {
            path = shaft.CGPath
            strokeColor = color.CGColor
            lineWidth = STROKE_POINTS
            fillColor = null
        })
        target.addSublayer(CAShapeLayer().apply {
            path = head.CGPath
            fillColor = color.CGColor
            strokeColor = null
        })
    }

    private fun setupAnnotationList() {
        listHeader = UILabel().apply {
            textColor = palette.onSurfaceVariant
            font = UIFont.systemFontOfSize(12.0, weight = UIFontWeightSemibold)
        }
        view.addSubview(listHeader)
        listScroll = UIScrollView().apply {
            backgroundColor = UIColor.clearColor
            showsVerticalScrollIndicator = false
            alwaysBounceVertical = false
            keyboardDismissMode = UIScrollViewKeyboardDismissMode.UIScrollViewKeyboardDismissModeInteractive
        }
        view.addSubview(listScroll)
    }

    private val cards = mutableListOf<UIView>()

    /**
     * Mark cards, the shared screen's `AnnotationListItem`: color dot, ↗, "#N Arrow", ✕;
     * arrows and boxes get a "Comment (optional)" field (no autofocus). Rebuilt
     * on add/remove/select; editing a comment only changes the model.
     */
    private fun refreshAnnotationList() {
        cards.forEach { card ->
            card.subviews.forEach { roles.remove(it) }
            card.removeFromSuperview()
        }
        cards.clear()
        cardTags.forEach { buttonActions.remove(it) }
        cardTags.clear()
        commentFields.clear()
        activeField = null
        listHeader.text = Strings.annotationsTitle(annotations.size)
        annotations.forEachIndexed { index, annotation -> cards += buildCard(index, annotation) }
        cards.forEach(listScroll::addSubview)
        layoutCards(view.bounds.useContents { size.width })
    }

    private fun cardHeight(annotation: Annotation): Double =
        if (annotation.supportsLabel) 10.0 + 28.0 + 8.0 + 36.0 + 10.0 else 10.0 + 40.0 + 10.0

    private fun layoutCards(vw: Double) {
        var y = 0.0
        val w = vw - 32.0
        cards.forEachIndexed { index, card ->
            val annotation = annotations.getOrNull(index) ?: return@forEachIndexed
            val h = cardHeight(annotation)
            card.setFrame(CGRectMake(16.0, y, w, h))
            card.subviews.forEach { sub ->
                val v = sub as? UIView ?: return@forEach
                when (roles[v]) {
                    "delete" -> v.setFrame(CGRectMake(w - 14.0 - 32.0, 10.0, 32.0, 28.0))
                    "title" -> v.setFrame(CGRectMake(14.0 + 10.0 + 10.0 + 14.0 + 8.0, 10.0, w - 70.0 - 46.0, 28.0))
                    "subtitle" -> v.setFrame(CGRectMake(56.0, 34.0, w - 70.0 - 46.0, 16.0))
                    "comment" -> v.setFrame(CGRectMake(14.0, 10.0 + 28.0 + 8.0, w - 28.0, 36.0))
                }
            }
            y += h + 8.0
        }
        listScroll.setContentSize(CGSizeMake(vw, y + 8.0))
    }

    private fun buildCard(index: Int, annotation: Annotation): UIView {
        val selected = index == selectedIndex
        val markColor = annotationColor(annotation)
        val (typeIcon, typeName, subtitle) = annotation.display(DebugFeedbackAnnotationStrings)
        val card = UIView().apply {
            backgroundColor = if (selected) palette.selection else palette.surface
            layer.cornerRadius = CARD_RADIUS
            layer.borderWidth = 1.0
            layer.borderColor = (if (selected) markColor else palette.outline).CGColor
            clipsToBounds = true
        }
        // Tap on the card selects its mark (Android `onSelect`).
        val select = UIButton.buttonWithType(UIButtonTypeCustom)
        select.setFrame(CGRectMake(0.0, 0.0, 2000.0, 48.0))
        cardTags += bind(select) {
            if (selectedIndex != index) {
                selectedIndex = index
                redrawCanvas()
                refreshAnnotationList()
            }
        }
        card.addSubview(select)
        card.addSubview(UIView(frame = CGRectMake(14.0, 19.0, 10.0, 10.0)).apply {
            backgroundColor = markColor
            layer.cornerRadius = 5.0
            setUserInteractionEnabled(false)
        })
        card.addSubview(UILabel(frame = CGRectMake(34.0, 10.0, 14.0, 28.0)).apply {
            text = typeIcon
            textColor = palette.onSurfaceVariant
            font = UIFont.systemFontOfSize(14.0)
        })
        card.addSubview(UILabel().apply {
            roles[this] = "title"
            text = "#${index + 1} $typeName"
            textColor = palette.onSurface
            font = UIFont.systemFontOfSize(14.0, weight = UIFontWeightSemibold)
        })
        if (!annotation.supportsLabel && !subtitle.isNullOrBlank()) {
            card.addSubview(UILabel().apply {
                roles[this] = "subtitle"
                text = subtitle
                textColor = if (selected) palette.accent else palette.onSurfaceVariant
                font = UIFont.systemFontOfSize(12.0)
                lineBreakMode = NSLineBreakByTruncatingTail
            })
        }
        val delete = UIButton.buttonWithType(UIButtonTypeSystem)
        roles[delete] = "delete"
        delete.setImage(symbol("xmark", 11.0), forState = UIControlStateNormal)
        delete.tintColor = palette.error
        delete.backgroundColor = palette.surfaceVariant
        delete.layer.cornerRadius = 8.0
        delete.accessibilityLabel = Strings.a11yRemove
        cardTags += bind(delete) {
            if (index in annotations.indices) {
                if (selectedIndex == index) selectedIndex = -1 else if (selectedIndex > index) selectedIndex--
                annotations.removeAt(index)
                marksChanged()
            }
        }
        card.addSubview(delete)
        if (annotation.supportsLabel) {
            val field = UITextField().apply {
                roles[this] = "comment"
                text = annotation.editableLabel.orEmpty()
                textColor = palette.onSurface
                tintColor = palette.accent
                font = UIFont.systemFontOfSize(14.0)
                backgroundColor = palette.surfaceVariant
                layer.cornerRadius = 8.0
                leftView = UIView(frame = CGRectMake(0.0, 0.0, 10.0, 36.0))
                leftViewMode = UITextFieldViewMode.UITextFieldViewModeAlways
                rightView = UIView(frame = CGRectMake(0.0, 0.0, 10.0, 36.0))
                rightViewMode = UITextFieldViewMode.UITextFieldViewModeAlways
                returnKeyType = UIReturnKeyType.UIReturnKeyDone
                keyboardAppearance = UIKeyboardAppearanceDark
                attributedPlaceholder = NSAttributedString.create(
                    string = Strings.commentOptionalPlaceholder,
                    attributes = mapOf<Any?, Any?>(NSForegroundColorAttributeName to palette.onSurfaceVariant),
                )
            }
            val tag = nextTag++
            field.tag = tag
            commentFields[tag] = index
            field.addTarget(this, NSSelectorFromString("commentChanged:"), UIControlEventEditingChanged)
            field.addTarget(this, NSSelectorFromString("commentBegan:"), UIControlEventEditingDidBegin)
            // A target for DidEndOnExit makes Return close the keyboard.
            field.addTarget(this, NSSelectorFromString("commentReturn:"), UIControlEventEditingDidEndOnExit)
            card.addSubview(field)
        }
        return card
    }

    @ObjCAction
    fun commentChanged(sender: UITextField) {
        val index = commentFields[sender.tag] ?: return
        val label = sender.text.orEmpty().ifBlank { null }
        annotations[index] = when (val a = annotations.getOrNull(index) ?: return) {
            is Annotation.Arrow -> a.copy(label = label)
            is Annotation.Rect -> a.copy(label = label)
            else -> a
        }
    }

    @ObjCAction
    fun commentBegan(sender: UITextField) {
        activeField = sender
    }

    @ObjCAction
    fun commentReturn(sender: UITextField) {
        sender.resignFirstResponder()
    }

    private fun scrollToSelected() {
        val card = cards.getOrNull(selectedIndex) ?: return
        listScroll.scrollRectToVisible(card.frame, animated = true)
    }

    /** Comment field at the bottom of the screen: lift the screen just enough that the keyboard doesn't cover it. */
    private fun avoidKeyboard(keyboardTop: Double) {
        val field = activeField
        val screenH = UIScreen.mainScreen.bounds.useContents { size.height }
        if (field == null || keyboardTop >= screenH) {
            UIView.animateWithDuration(0.25) { view.setTransform(CGAffineTransformMakeTranslation(0.0, 0.0)) }
            return
        }
        view.setTransform(CGAffineTransformMakeTranslation(0.0, 0.0))
        val bottom = field.convertRect(field.bounds, toView = null).useContents { origin.y + size.height }
        val shift = (bottom + 16.0 - keyboardTop).coerceAtLeast(0.0)
        UIView.animateWithDuration(0.25) { view.setTransform(CGAffineTransformMakeTranslation(0.0, -shift)) }
    }

    private fun setupBottomBar() {
        if (voice != null) {
            val mic = iconChip(symbol("mic", 18.0), Strings.a11yRecordVoice) {
                val v = voice
                if (v.isRecording) v.stop() else v.startAuto()
            }
            view.addSubview(mic)
            micButton = mic
            if (!showDescription) {
                val label = UILabel().apply {
                    textColor = palette.onSurfaceVariant
                    font = UIFont.systemFontOfSize(12.0)
                }
                view.addSubview(label)
                audioLabel = label
            }
        }
        if (showDescription) {
            descriptionField = UITextField().apply {
                textColor = palette.onSurface
                tintColor = palette.accent
                backgroundColor = SnapbugColors.surfaceContainerLow.ui()
                layer.cornerRadius = 12.0
                layer.borderWidth = 1.0
                layer.borderColor = palette.outline.CGColor
                keyboardAppearance = UIKeyboardAppearanceDark
                leftView = UIView(frame = CGRectMake(0.0, 0.0, 12.0, 44.0))
                leftViewMode = UITextFieldViewMode.UITextFieldViewModeAlways
                attributedPlaceholder = NSAttributedString.create(
                    string = Strings.describeIssue,
                    attributes = mapOf<Any?, Any?>(NSForegroundColorAttributeName to SnapbugColors.textQuaternary.ui()),
                )
            }.also {
                it.addTarget(this, NSSelectorFromString("commentBegan:"), UIControlEventEditingDidBegin)
                it.addTarget(this, NSSelectorFromString("commentReturn:"), UIControlEventEditingDidEndOnExit)
                view.addSubview(it)
            }
        }
        onRecordVideo?.let { record ->
            val video = iconChip(symbol("video", 18.0), Strings.a11yRecordVideo) { record() }
            view.addSubview(video)
            videoButton = video
        }

        // "Auto · Bug · Idea" (Android `ReportTypeRow`): remembered and read when the report is built.
        reportTypeTitle = UILabel().apply {
            text = Strings.reportType
            textColor = palette.onSurface
            font = UIFont.systemFontOfSize(14.0)
        }
        reportTypeControl = UISegmentedControl(
            items = listOf(Strings.reportTypeAuto, Strings.reportTypeBug, Strings.reportTypeIdea),
        ).apply {
            // Every report starts from "Auto"; a choice left by an earlier, unsent screen is dropped.
            reportTypeChoice.reset()
            // No project picker here: drop one left by another send screen so it can't ride along.
            reportProjectChoice.reset()
            selectedSegmentIndex = 0L
            selectedSegmentTintColor = palette.accent.colorWithAlphaComponent(0.18)
            setTitleTextAttributes(
                mapOf<Any?, Any?>(NSForegroundColorAttributeName to palette.onSurface),
                forState = UIControlStateNormal,
            )
            setTitleTextAttributes(
                mapOf<Any?, Any?>(NSForegroundColorAttributeName to palette.onSurface),
                forState = UIControlStateSelected,
            )
            addTarget(this@AnnotationViewController, NSSelectorFromString("reportTypeChanged:"), UIControlEventValueChanged)
        }
        view.addSubview(reportTypeTitle)
        view.addSubview(reportTypeControl)

        // "Autopilot" (Android `AutopilotRow`): the choice is remembered and read when the report is built.
        autopilotTitle = UILabel().apply {
            text = Strings.autopilot
            textColor = palette.onSurface
            font = UIFont.systemFontOfSize(14.0)
        }
        autopilotHint = UILabel().apply {
            text = Strings.autopilotHint
            textColor = palette.onSurfaceVariant
            font = UIFont.systemFontOfSize(12.0)
            numberOfLines = 2
            adjustsFontSizeToFitWidth = true
            minimumScaleFactor = 0.85
        }
        autopilotSwitch = UISwitch().apply {
            setOn(reportAutopilot.isEnabled())
            onTintColor = palette.accent
            addTarget(this@AnnotationViewController, NSSelectorFromString("autopilotChanged:"), UIControlEventValueChanged)
        }
        view.addSubview(autopilotTitle)
        view.addSubview(autopilotHint)
        view.addSubview(autopilotSwitch)

        val ask = onAskAi
        if (ask != null) {
            // Ask AI: a tonal graphite pill with the label in the accent (`AiPillButton`).
            val btn = pill("✦ ${Strings.menuAskAi}", palette.aiFill, palette.onAi) { ask(annotations.toList()) }
            view.addSubview(btn)
            askAiButton = btn
        }
        primaryButton = pill(fromSheet?.doneLabel ?: Strings.send, palette.ctaFill, palette.onCta) { primaryTapped() }
        view.addSubview(primaryButton)
    }

    /** "Done" (from the sheet) or "Send". */
    private fun primaryTapped() {
        view.endEditing(true)
        val sheet = fromSheet
        if (sheet != null) {
            // "Done": the clip is closed against the live marks, everything goes back to the sheet.
            voice?.stop()
            sheet.onDone(annotations.toList(), descriptionField?.text ?: sheet.description, categoryChecks.toMap())
            return
        }
        // While voice is recording, "Send" is disabled: "Stop" first.
        if (voice?.isRecording == true) return
        val canvasW = drawingView.bounds.useContents { size.width }.toFloat()
        val canvasH = drawingView.bounds.useContents { size.height }.toFloat()
        val fullDescription = annotationReportDescription(descriptionField?.text ?: "", annotations)
        val consentCategories = ConsentSelectionMapper.fromChecks(categoryChecks.toMap()).consentCategories
        val finished = voice?.finish(annotations.toList())
        onSend(
            finished?.annotations ?: annotations.toList(),
            canvasW, canvasH, fullDescription, consentCategories,
            finished?.clipPaths.orEmpty(),
        )
    }

    /** Mic: ⏹ in the accent while recording; "Audio 0:12" next to it when there are clips. */
    private fun onVoiceChanged(recording: Boolean) {
        micButton?.let { mic ->
            mic.setImage(symbol(if (recording) "stop.fill" else "mic", 18.0), forState = UIControlStateNormal)
            mic.backgroundColor = if (recording) palette.activeTool else palette.surface
            mic.layer.borderColor = (if (recording) palette.activeTool else palette.outline).CGColor
            mic.tintColor = if (recording) palette.onActiveTool else palette.onSurface
            mic.accessibilityLabel = if (recording) Strings.a11yStopVoice else Strings.a11yRecordVoice
        }
        val seconds = voice?.totalSeconds ?: 0
        audioLabel?.text = if (!recording && seconds > 0) Strings.audioAttached(formatRecordingTime(seconds)) else ""
        // "Done" from the sheet is always enabled (the owner closes the clip itself), "Send" is not.
        if (fromSheet == null && ::primaryButton.isInitialized) {
            primaryButton.setEnabled(!recording)
            primaryButton.alpha = if (recording) 0.4 else 1.0
        }
    }

    /** `IconToolChip`: a 20 icon in a chip with 12/8 padding; active means accent fill. */
    private fun iconChip(image: UIImage?, a11y: String, action: () -> Unit): UIButton =
        chipButton(image, a11y, action)

    private fun pill(title: String, fill: UIColor, text: UIColor, action: () -> Unit): UIButton {
        val btn = UIButton.buttonWithType(UIButtonTypeCustom)
        btn.setTitle(title, forState = UIControlStateNormal)
        btn.setTitleColor(text, forState = UIControlStateNormal)
        btn.setTitleColor(text.colorWithAlphaComponent(0.6), forState = UIControlStateHighlighted)
        btn.titleLabel?.font = UIFont.systemFontOfSize(15.0, weight = UIFontWeightSemibold)
        btn.titleLabel?.adjustsFontSizeToFitWidth = true
        btn.titleLabel?.minimumScaleFactor = 0.8
        btn.backgroundColor = fill
        btn.layer.cornerRadius = CTA_HEIGHT / 2.0
        btn.clipsToBounds = true
        bind(btn, action)
        return btn
    }

    @ObjCAction
    fun reportTypeChanged(sender: UISegmentedControl) {
        reportTypeChoice.set(listOf(null, ReportType.BUG, ReportType.IDEA)[sender.selectedSegmentIndex.toInt()])
    }

    @ObjCAction
    fun autopilotChanged(sender: UISwitch) {
        reportAutopilot.setEnabled(sender.on)
    }

    private val switchCategories = mutableMapOf<Long, ReportDataCategory>()

    /** Bottom sheet over the screen (Android `ReportDataSheet`): scrim, handle, title, toggles. */
    private fun showReportData() {
        if (reportDataOverlay != null) return
        view.endEditing(true)
        val overlay = UIView()
        val scrim = UIButton.buttonWithType(UIButtonTypeCustom)
        scrim.backgroundColor = UIColor.blackColor.colorWithAlphaComponent(0.5)
        roles[scrim] = "scrim"
        bind(scrim) { hideReportData() }
        overlay.addSubview(scrim)
        val panel = UIView().apply {
            roles[this] = "panel"
            backgroundColor = palette.sheet
            layer.cornerRadius = 12.0
            layer.maskedCorners = kCALayerMinXMinYCorner or kCALayerMaxXMinYCorner
        }
        panel.addSubview(UIView().apply {
            roles[this] = "grabber"
            backgroundColor = palette.onSurfaceVariant.colorWithAlphaComponent(0.4)
            layer.cornerRadius = 2.0
        })
        panel.addSubview(UILabel().apply {
            roles[this] = "title"
            text = Strings.reportDataTitle
            textColor = palette.onSurface
            font = UIFont.systemFontOfSize(16.0, weight = UIFontWeightSemibold)
        })
        switchCategories.clear()
        ReportDataCategory.entries.forEachIndexed { i, category ->
            panel.addSubview(UILabel().apply {
                roles[this] = "row$i"
                text = reportDataCategoryLabel(category)
                textColor = palette.onSurface
                font = UIFont.systemFontOfSize(16.0)
            })
            panel.addSubview(UISwitch().apply {
                roles[this] = "switch$i"
                setOn(categoryChecks[category] == true)
                onTintColor = palette.accent
                val tag = nextTag++
                this.tag = tag
                switchCategories[tag] = category
                addTarget(this@AnnotationViewController, NSSelectorFromString("consentChanged:"), UIControlEventValueChanged)
            })
        }
        overlay.addSubview(panel)
        view.addSubview(overlay)
        reportDataOverlay = overlay
        layoutReportData(overlay)
    }

    private fun layoutReportData(overlay: UIView) {
        val vw = view.bounds.useContents { size.width }
        val vh = view.bounds.useContents { size.height }
        val safeBottom = view.safeAreaInsets.useContents { bottom }
        overlay.setFrame(view.bounds)
        val rowH = 48.0
        val panelH = 8.0 + 4.0 + 16.0 + 24.0 + 8.0 + ReportDataCategory.entries.size * rowH + 16.0 + safeBottom
        overlay.subviews.forEach { sub ->
            val v = sub as? UIView ?: return@forEach
            when (roles[v]) {
                "scrim" -> v.setFrame(CGRectMake(0.0, 0.0, vw, vh))
                "panel" -> {
                    v.setFrame(CGRectMake(0.0, vh - panelH, vw, panelH))
                    v.subviews.forEach { inner ->
                        val iv = inner as? UIView ?: return@forEach
                        val id = roles[iv].orEmpty()
                        when {
                            id == "grabber" -> iv.setFrame(CGRectMake((vw - 32.0) / 2.0, 8.0, 32.0, 4.0))
                            id == "title" -> iv.setFrame(CGRectMake(16.0, 28.0, vw - 32.0, 24.0))
                            id.startsWith("row") -> {
                                val i = id.removePrefix("row").toInt()
                                iv.setFrame(CGRectMake(16.0, 60.0 + i * rowH, vw - 32.0 - 63.0, rowH))
                            }
                            id.startsWith("switch") -> {
                                val i = id.removePrefix("switch").toInt()
                                iv.setFrame(CGRectMake(vw - 16.0 - 51.0, 60.0 + i * rowH + (rowH - 31.0) / 2.0, 51.0, 31.0))
                            }
                        }
                    }
                }
            }
        }
    }

    private fun hideReportData() {
        reportDataOverlay?.let { overlay ->
            overlay.subviews.forEach { v ->
                (v as? UIView)?.subviews?.forEach { roles.remove(it) }
                roles.remove(v)
            }
        }
        reportDataOverlay?.removeFromSuperview()
        reportDataOverlay = null
    }

    @ObjCAction
    fun consentChanged(sender: UISwitch) {
        val category = switchCategories[sender.tag] ?: return
        categoryChecks[category] = sender.on
        refreshMoreMenu()
    }

    /**
     * First-run coaching overlay ("draw an arrow"), the counterpart of Android's
     * `FirstTimeArrowHintOverlay`. Shown once per install; any tap dismisses it.
     */
    private fun showFirstTimeHintIfNeeded() {
        val defaults = NSUserDefaults.standardUserDefaults
        if (defaults.boolForKey(HINT_SHOWN_KEY)) return
        defaults.setBool(true, forKey = HINT_SHOWN_KEY)
        val vw = view.bounds.useContents { size.width }
        val vh = view.bounds.useContents { size.height }
        val overlay = UIView(frame = CGRectMake(0.0, 0.0, vw, vh)).apply {
            backgroundColor = UIColor.blackColor.colorWithAlphaComponent(0.72)
            autoresizingMask = UIViewAutoresizingFlexibleWidth or UIViewAutoresizingFlexibleHeight
        }
        fun centered(text: String, y: Double, h: Double, font: UIFont, alpha: Double = 1.0, lines: Long = 1) =
            UILabel(frame = CGRectMake(32.0, y, vw - 64.0, h)).apply {
                this.text = text
                textColor = UIColor.whiteColor.colorWithAlphaComponent(alpha)
                textAlignment = NSTextAlignmentCenter
                this.font = font
                numberOfLines = lines
                autoresizingMask = UIViewAutoresizingFlexibleTopMargin or UIViewAutoresizingFlexibleBottomMargin or UIViewAutoresizingFlexibleWidth
            }
        overlay.addSubview(centered(Strings.hintTitle, vh / 2 - 60.0, 30.0, UIFont.boldSystemFontOfSize(22.0)))
        overlay.addSubview(centered(Strings.hintSubtitle, vh / 2 - 24.0, 48.0, UIFont.systemFontOfSize(15.0), lines = 2))
        overlay.addSubview(centered(Strings.hintDismiss, vh / 2 + 36.0, 20.0, UIFont.systemFontOfSize(13.0), alpha = 0.7))
        overlay.addGestureRecognizer(UITapGestureRecognizer(target = this, action = NSSelectorFromString("hintTapped:")))
        hintOverlay = overlay
        view.addSubview(overlay)
    }

    @ObjCAction
    fun hintTapped(sender: UITapGestureRecognizer) {
        hintOverlay?.removeFromSuperview()
        hintOverlay = null
    }
}

/** Distance from a point to a segment: hit-testing a touch against an arrow. */
private fun distanceToSegment(px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double): Double {
    val dx = bx - ax
    val dy = by - ay
    val len2 = dx * dx + dy * dy
    if (len2 == 0.0) return sqrt((px - ax) * (px - ax) + (py - ay) * (py - ay))
    val t = (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
    val cx = ax + t * dx
    val cy = ay + t * dy
    return sqrt((px - cx) * (px - cx) + (py - cy) * (py - cy))
}
