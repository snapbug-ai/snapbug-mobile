@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, ExperimentalNativeApi::class)

package io.snapbug.sdk.lite

import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackIos
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.snapbug.annotation.ReportSheetColors
import io.snapbug.annotation.ReportSheetController
import io.snapbug.annotation.ReportSheetStrings
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRect
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSLocale
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSString
import platform.Foundation.create
import platform.Foundation.preferredLanguages
import platform.UIKit.NSFontAttributeName
import platform.UIKit.NSForegroundColorAttributeName
import platform.UIKit.NSLayoutConstraint
import platform.UIKit.NSTextAlignmentCenter
import platform.UIKit.UIAction
import platform.UIKit.UIBezierPath
import platform.UIKit.UIButton
import platform.UIKit.UIButtonConfiguration
import platform.UIKit.UIButtonConfigurationCornerStyleCapsule
import platform.UIKit.UIButtonTypeSystem
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UIFont
import platform.UIKit.UIFontWeightBold
import platform.UIKit.UIFontWeightMedium
import platform.UIKit.UIFontWeightSemibold
import platform.UIKit.UIGestureRecognizerStateBegan
import platform.UIKit.UIGestureRecognizerStateChanged
import platform.UIKit.UIGestureRecognizerStateEnded
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImagePNGRepresentation
import platform.UIKit.UIImageView
import platform.UIKit.UILabel
import platform.UIKit.UILayoutConstraintAxisVertical
import platform.UIKit.UIModalPresentationFullScreen
import platform.UIKit.UIPanGestureRecognizer
import platform.UIKit.UIStackView
import platform.UIKit.UIStackViewAlignmentCenter
import platform.UIKit.UIStackViewDistributionEqualCentering
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIView
import platform.UIKit.UIViewContentMode
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.drawAtPoint
import platform.UIKit.sizeWithAttributes
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Lite's side of the iOS report sheet: the sheet itself is the shared `:annotation`
// ReportSheetController (SNA-268); here — lite's texts, its arrow editor and the send to the cloud
// inbox. Graphite colors from design-tokens (theme `dark`), like the Android SDK.

private object LiteColors {
    val surface = rgb(0x0A0B0D)
    val raised = rgb(0x212226)
    val text = rgb(0xE9E9EB)
    val textSecondary = rgb(0xA3A5AC)

    /** The arrow color of the shared annotation editor (SnapbugAnnotationColors.mark). */
    val mark = rgb(0xFF3B30)

    private fun rgb(value: Int) = UIColor.colorWithRed(
        red = ((value shr 16) and 0xFF) / 255.0,
        green = ((value shr 8) and 0xFF) / 255.0,
        blue = (value and 0xFF) / 255.0,
        alpha = 1.0,
    )
}

private object LiteStrings {
    private val ru = (NSLocale.preferredLanguages.firstOrNull() as? String ?: "en").lowercase().startsWith("ru")
    /** Every text the shared sheet shows, in both locales. */
    val sheet = ReportSheetStrings(
        title = if (ru) "Сообщить о проблеме" else "Report a problem",
        describe = if (ru) "Что пошло не так?" else "What went wrong?",
        markUp = if (ru) "Отметить" else "Mark up",
        send = if (ru) "Отправить" else "Send",
    )
    val sent = if (ru) "Спасибо, отправлено" else "Thanks, sent"
    val failed = if (ru) "Не удалось отправить, попробуйте ещё раз" else "Couldn't send, try again"
    val done = if (ru) "Готово" else "Done"
    val markHint = if (ru) "Проведите пальцем, чтобы нарисовать стрелку" else "Drag to draw an arrow"
}

/** An arrow in normalized [0…1] screenshot coordinates. */
internal data class LiteArrow(val fromX: Double, val fromY: Double, val toX: Double, val toY: Double)

/**
 * The lite report sheet: the shared [ReportSheetController] (`:annotation`, the same sheet the
 * full SDK shows) without the full SDK's slots — thumbnail, description, Send, exactly the
 * release layout it had before the move. The thumbnail opens lite's arrow editor; the arrows live
 * here, with the sheet.
 */
internal fun liteReportSheet(screenshot: UIImage, screen: String): UIViewController {
    var arrows: List<LiteArrow> = emptyList()
    val scope: CoroutineScope = MainScope()
    // Weak: the sheet's own callbacks hold this reference, and a strong one would be a cycle
    // through an ObjC object that the Kotlin GC never collects — every report would leak a sheet.
    var sheetRef: WeakReference<ReportSheetController>? = null
    fun sheet(): ReportSheetController? = sheetRef?.get()

    fun sendFailed() {
        val current = sheet() ?: return
        current.setSending(false)
        showToast(LiteStrings.failed, current.view.window)
    }

    fun send(description: String) {
        sheet()?.setSending(true)
        val shot = screenshot
        val marks = arrows
        scope.launch {
            // PNG encoding and the annotated render take hundreds of ms on older phones — off
            // the main thread, so the spinner shows and the UI stays live.
            val (png, annotated) = withContext(Dispatchers.Default) {
                UIImagePNGRepresentation(shot) to
                    if (marks.isEmpty()) null else UIImagePNGRepresentation(renderArrows(shot, marks))
            }
            if (png == null) return@launch sendFailed()
            SnapbugLiteIos.submit(
                description = description,
                screen = screen,
                screenshotPng = png,
                annotatedPng = annotated,
                arrows = marks.map { SnapbugLiteArrow(it.fromX, it.fromY, it.toX, it.toY) },
            ) { ok ->
                if (!ok) return@submit sendFailed()
                // From the presenter: it closes this sheet and anything still above it.
                val host = sheet()?.presentingViewController
                host?.dismissViewControllerAnimated(true) { showToast(LiteStrings.sent, host.view.window) }
            }
        }
    }

    val theme = SnapbugDebugFeedbackIos.resolvedSheetTheme()
    val controller = ReportSheetController(
        preview = screenshot,
        strings = LiteStrings.sheet,
        onMarkUp = {
            // Done — в акценте хоста, как редактор полного SDK (SNA-272); сам редактор графитовый.
            val editor = LiteMarkupController(screenshot, arrows, theme.dark) { edited ->
                arrows = edited
                sheet()?.setPreview(if (arrows.isEmpty()) screenshot else renderArrows(screenshot, arrows), arrows.size)
            }
            sheet()?.presentViewController(editor, animated = true, completion = null)
        },
        onSend = ::send,
        theme = theme,
    )
    sheetRef = WeakReference(controller)
    return controller
}

/** Full-screen arrow editor: drag draws an arrow, undo removes the last one, Done hands the
 *  arrows back to the sheet, ✕ drops this edit. */
internal class LiteMarkupController(
    private val screenshot: UIImage,
    initial: List<LiteArrow>,
    /** Акцент «Готово» — палитра темы шторки хоста (SNA-272). */
    private val accent: ReportSheetColors = ReportSheetColors.Dark,
    private val onDone: (List<LiteArrow>) -> Unit,
) : UIViewController(nibName = null, bundle = null) {

    private val arrows = initial.toMutableList()
    private val imageView = UIImageView()
    private val overlay = ArrowOverlay()
    private var dragStart: Pair<Double, Double>? = null

    init {
        modalPresentationStyle = UIModalPresentationFullScreen
        overrideUserInterfaceStyle = UIUserInterfaceStyle.UIUserInterfaceStyleDark
    }

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = LiteColors.surface

        val close = iconButton("xmark") { dismissViewControllerAnimated(true, completion = null) }
        val undo = iconButton("arrow.uturn.backward") {
            if (arrows.isNotEmpty()) arrows.removeAt(arrows.lastIndex)
            redraw()
        }
        val hint = UILabel().apply {
            text = LiteStrings.markHint
            font = UIFont.systemFontOfSize(13.0)
            textColor = LiteColors.textSecondary
            textAlignment = NSTextAlignmentCenter
        }
        val top = UIStackView(listOf(close, hint, undo)).apply {
            distribution = UIStackViewDistributionEqualCentering
            alignment = UIStackViewAlignmentCenter
        }

        imageView.image = screenshot
        imageView.contentMode = UIViewContentMode.UIViewContentModeScaleAspectFit
        imageView.userInteractionEnabled = true
        overlay.backgroundColor = UIColor.clearColor
        overlay.userInteractionEnabled = false
        imageView.addSubview(overlay)
        imageView.addGestureRecognizer(UIPanGestureRecognizer(this, NSSelectorFromString("pan:")))

        val done = UIButton.buttonWithType(UIButtonTypeSystem).apply {
            configuration = primaryButton(LiteStrings.done, accent.accent.uiColor(), accent.onAccent.uiColor())
            addAction(UIAction.actionWithHandler { _ ->
                onDone(arrows.toList())
                dismissViewControllerAnimated(true, completion = null)
            }, UIControlEventTouchUpInside)
        }

        val column = UIStackView(listOf(top, imageView, done)).apply {
            axis = UILayoutConstraintAxisVertical
            spacing = 12.0
            translatesAutoresizingMaskIntoConstraints = false
        }
        view.addSubview(column)
        val guide = view.safeAreaLayoutGuide
        NSLayoutConstraint.activateConstraints(
            listOf(
                column.topAnchor.constraintEqualToAnchor(guide.topAnchor, 8.0),
                column.bottomAnchor.constraintEqualToAnchor(guide.bottomAnchor, -8.0),
                column.leadingAnchor.constraintEqualToAnchor(guide.leadingAnchor, 16.0),
                column.trailingAnchor.constraintEqualToAnchor(guide.trailingAnchor, -16.0),
                done.heightAnchor.constraintEqualToConstant(48.0),
                close.widthAnchor.constraintEqualToConstant(40.0),
                undo.widthAnchor.constraintEqualToConstant(40.0),
            ),
        )
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        overlay.setFrame(imageRect())
        redraw()
    }

    private fun iconButton(symbol: String, onTap: () -> Unit): UIButton =
        UIButton.buttonWithType(UIButtonTypeSystem).apply {
            setImage(UIImage.systemImageNamed(symbol), UIControlStateNormal)
            tintColor = LiteColors.text
            backgroundColor = LiteColors.raised
            layer.cornerRadius = 12.0
            heightAnchor.constraintEqualToConstant(40.0).active = true
            addAction(UIAction.actionWithHandler { _ -> onTap() }, UIControlEventTouchUpInside)
        }

    /** Where the aspect-fit screenshot actually sits inside [imageView]. */
    private fun imageRect(): CValue<CGRect> {
        val (bw, bh) = imageView.bounds.useContents { size.width to size.height }
        val (iw, ih) = screenshot.size.useContents { width to height }
        if (iw <= 0 || ih <= 0 || bw <= 0) return CGRectMake(0.0, 0.0, 0.0, 0.0)
        val scale = min(bw / iw, bh / ih)
        val fw = iw * scale
        val fh = ih * scale
        return CGRectMake((bw - fw) / 2, (bh - fh) / 2, fw, fh)
    }

    private fun normalized(x: Double, y: Double): Pair<Double, Double> = imageRect().useContents {
        if (size.width <= 0) return@useContents 0.0 to 0.0
        ((x - origin.x) / size.width).coerceIn(0.0, 1.0) to ((y - origin.y) / size.height).coerceIn(0.0, 1.0)
    }

    @ObjCAction
    fun pan(gesture: UIPanGestureRecognizer) {
        val (lx, ly) = gesture.locationInView(imageView).useContents { x to y }
        val point = normalized(lx, ly)
        when (gesture.state) {
            UIGestureRecognizerStateBegan -> {
                val (tx, ty) = gesture.translationInView(imageView).useContents { x to y }
                dragStart = normalized(lx - tx, ly - ty)
                overlay.draft = dragStart?.let { LiteArrow(it.first, it.second, point.first, point.second) }
            }
            UIGestureRecognizerStateChanged ->
                overlay.draft = dragStart?.let { LiteArrow(it.first, it.second, point.first, point.second) }
            else -> {
                val start = dragStart
                if (gesture.state == UIGestureRecognizerStateEnded && start != null) {
                    val (w, h) = overlay.bounds.useContents { size.width to size.height }
                    if (hypot((point.first - start.first) * w, (point.second - start.second) * h) > 16) {
                        arrows += LiteArrow(start.first, start.second, point.first, point.second)
                    }
                }
                dragStart = null
                overlay.draft = null
            }
        }
        redraw()
    }

    private fun redraw() {
        overlay.arrows = arrows.toList()
        overlay.setNeedsDisplay()
    }
}

/** Draws arrows (normalized coordinates) over its own bounds. */
private class ArrowOverlay : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    var arrows: List<LiteArrow> = emptyList()
    var draft: LiteArrow? = null

    override fun drawRect(rect: CValue<CGRect>) {
        val (w, h) = bounds.useContents { size.width to size.height }
        drawArrows(arrows + listOfNotNull(draft), w, h)
    }
}

/** The screenshot with the arrows burnt in, at the screenshot's own size. Any thread. */
private fun renderArrows(image: UIImage, arrows: List<LiteArrow>): UIImage {
    val format = UIGraphicsImageRendererFormat().apply { scale = image.scale }
    return UIGraphicsImageRenderer(size = image.size, format = format).imageWithActions { _ ->
        image.drawAtPoint(CGPointMake(0.0, 0.0))
        image.size.useContents { drawArrows(arrows, width, height) }
    }
}

/** Red shaft with a white halo, an arrow head and a numbered dot at the tail, as in the
 *  shared annotation editor — into the current graphics context, over a [w]×[h] area. */
private fun drawArrows(arrows: List<LiteArrow>, w: Double, h: Double) {
    val unit = max(w, h) / 400
    arrows.forEachIndexed { index, arrow ->
        val fx = arrow.fromX * w
        val fy = arrow.fromY * h
        val tx = arrow.toX * w
        val ty = arrow.toY * h
        val angle = atan2(ty - fy, tx - fx)
        val head = 9 * unit
        val path = UIBezierPath().apply {
            moveToPoint(CGPointMake(fx, fy))
            addLineToPoint(CGPointMake(tx, ty))
            moveToPoint(CGPointMake(tx - head * cos(angle - PI / 6), ty - head * sin(angle - PI / 6)))
            addLineToPoint(CGPointMake(tx, ty))
            addLineToPoint(CGPointMake(tx - head * cos(angle + PI / 6), ty - head * sin(angle + PI / 6)))
            lineCapStyle = platform.CoreGraphics.CGLineCap.kCGLineCapRound
            lineJoinStyle = platform.CoreGraphics.CGLineJoin.kCGLineJoinRound
        }
        UIColor.whiteColor.setStroke()
        path.lineWidth = 5 * unit
        path.stroke()
        LiteColors.mark.setStroke()
        path.lineWidth = 2.6 * unit
        path.stroke()

        val radius = 7 * unit
        LiteColors.mark.setFill()
        UIBezierPath.bezierPathWithOvalInRect(CGRectMake(fx - radius, fy - radius, radius * 2, radius * 2)).fill()
        val label = NSString.create(string = "${index + 1}")
        val attrs = mapOf<Any?, Any?>(
            NSFontAttributeName to UIFont.systemFontOfSize(9 * unit, UIFontWeightBold),
            NSForegroundColorAttributeName to UIColor.whiteColor,
        )
        val (lw, lh) = label.sizeWithAttributes(attrs).useContents { width to height }
        label.drawAtPoint(CGPointMake(fx - lw / 2, fy - lh / 2), withAttributes = attrs)
    }
}

private fun primaryButton(title: String?, background: UIColor, foreground: UIColor): UIButtonConfiguration =
    UIButtonConfiguration.filledButtonConfiguration().apply {
        baseBackgroundColor = background
        baseForegroundColor = foreground
        cornerStyle = UIButtonConfigurationCornerStyleCapsule
        setTitle(title)
    }

/** A short capsule message near the bottom of [window] — the lite stand-in for a toast. */
private fun showToast(text: String, window: UIWindow?) {
    window ?: return
    val label = UILabel().apply {
        this.text = text
        font = UIFont.systemFontOfSize(14.0, UIFontWeightMedium)
        textColor = LiteColors.text
        translatesAutoresizingMaskIntoConstraints = false
    }
    val toast = UIView().apply {
        backgroundColor = LiteColors.raised
        layer.cornerRadius = 18.0
        alpha = 0.0
        translatesAutoresizingMaskIntoConstraints = false
        addSubview(label)
    }
    window.addSubview(toast)
    NSLayoutConstraint.activateConstraints(
        listOf(
            toast.centerXAnchor.constraintEqualToAnchor(window.centerXAnchor),
            toast.bottomAnchor.constraintEqualToAnchor(window.safeAreaLayoutGuide.bottomAnchor, -24.0),
            toast.heightAnchor.constraintEqualToConstant(36.0),
            label.centerYAnchor.constraintEqualToAnchor(toast.centerYAnchor),
            label.leadingAnchor.constraintEqualToAnchor(toast.leadingAnchor, 16.0),
            label.trailingAnchor.constraintEqualToAnchor(toast.trailingAnchor, -16.0),
        ),
    )
    UIView.animateWithDuration(0.2) { toast.alpha = 1.0 }
    UIView.animateWithDuration(0.3, delay = 2.0, options = 0u, animations = { toast.alpha = 0.0 }) { _ ->
        toast.removeFromSuperview()
    }
}

/** ARGB `0xAARRGGBB` ([ReportSheetColors]) → UIColor. */
private fun Long.uiColor(): UIColor = UIColor.colorWithRed(
    red = ((this shr 16) and 0xFF) / 255.0,
    green = ((this shr 8) and 0xFF) / 255.0,
    blue = (this and 0xFF) / 255.0,
    alpha = ((this shr 24) and 0xFF) / 255.0,
)
