@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package io.snapbug.sdk.debugfeedback.flow

import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.issues.RunViewController
import io.snapbug.sdk.debugfeedback.recorder.SnapbugOwnedWindows
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSTimer
import platform.UIKit.*

/**
 * «Нужно ваше решение» на iOS (SNA-228): баннер сверху по [FlowDecisions.needed], тап — экран
 * прогона задачи ([RunViewController]), где отвечают на вопросы и принимают план. Системных
 * уведомлений нет: они потребовали бы у хоста разрешения, а баннер виден, пока приложение открыто;
 * пропущенное решение демон дошлёт при следующем подключении.
 */
internal object DecisionBanner {
    private var started = false
    private var bannerWindow: UIWindow? = null
    private var runWindow: UIWindow? = null
    private var hideTimer: NSTimer? = null

    /** С главного потока. */
    fun start() {
        if (started) return
        started = true
        FlowDecisions.start()
        CoroutineScope(SupervisorJob() + Dispatchers.Main).launch {
            FlowDecisions.needed.collect { show(it) }
        }
    }

    private fun show(decision: DecisionNeeded) {
        val scene = windowScene() ?: return
        dismissBanner()
        val screenW = UIScreen.mainScreen.bounds.useContents { size.width }
        val width = minOf(screenW - 24.0, 420.0)
        val height = 72.0
        val text = listOfNotNull(Strings.decisionGate(decision.gate), decision.title?.let { "«$it»" }).joinToString(" · ")
        val window = UIWindow(windowScene = scene)
        SnapbugOwnedWindows.register(window)
        window.apply {
            setFrame(CGRectMake((screenW - width) / 2, 54.0, width, height))
            windowLevel = UIWindowLevelAlert + 300
            backgroundColor = UIColor.clearColor
            rootViewController = BannerViewController(Strings.decisionNeeded, text) {
                dismissBanner()
                openRun(decision)
            }
            setHidden(false)
        }
        bannerWindow = window
        hideTimer = NSTimer.scheduledTimerWithTimeInterval(interval = 8.0, repeats = false) { _ -> dismissBanner() }
    }

    private fun openRun(decision: DecisionNeeded) {
        val scene = windowScene() ?: return
        dismissRun()
        val vc = RunViewController(decision.taskId, decision.title ?: Strings.taskDetailTitle, onBack = { dismissRun() })
        val window = UIWindow(windowScene = scene)
        SnapbugOwnedWindows.register(window)
        window.apply {
            setFrame(UIScreen.mainScreen.bounds)
            windowLevel = UIWindowLevelAlert + 200
            backgroundColor = UIColor.systemBackgroundColor
            rootViewController = vc
        }
        window.makeKeyAndVisible()
        runWindow = window
    }

    private fun dismissBanner() {
        hideTimer?.invalidate()
        hideTimer = null
        bannerWindow?.let(SnapbugOwnedWindows::unregister)
        bannerWindow?.setHidden(true)
        bannerWindow?.rootViewController = null
        bannerWindow = null
    }

    private fun dismissRun() {
        (runWindow?.rootViewController as? RunViewController)?.dispose()
        runWindow?.let(SnapbugOwnedWindows::unregister)
        runWindow?.setHidden(true)
        runWindow?.rootViewController = null
        runWindow = null
    }

    private fun windowScene(): UIWindowScene? =
        (UIApplication.sharedApplication.connectedScenes as? Set<*>)?.firstOrNull { it is UIWindowScene } as? UIWindowScene
}

private class BannerViewController(
    private val heading: String,
    private val text: String,
    private val onTap: () -> Unit,
) : UIViewController(nibName = null, bundle = null) {

    override fun viewDidLoad() {
        super.viewDidLoad()
        val w = view.bounds.useContents { size.width }
        val h = view.bounds.useContents { size.height }
        view.backgroundColor = UIColor.clearColor
        val card = UIButton.buttonWithType(UIButtonTypeCustom) as UIButton
        card.setFrame(CGRectMake(0.0, 0.0, w, h))
        card.backgroundColor = UIColor.blackColor.colorWithAlphaComponent(0.9)
        card.layer.cornerRadius = 16.0
        card.clipsToBounds = true
        card.addTarget(this, NSSelectorFromString("tapped"), UIControlEventTouchUpInside)
        card.addSubview(UILabel(frame = CGRectMake(16.0, 12.0, w - 32.0, 20.0)).apply {
            text = heading
            textColor = UIColor.whiteColor
            font = UIFont.systemFontOfSize(15.0, weight = UIFontWeightSemibold)
        })
        card.addSubview(UILabel(frame = CGRectMake(16.0, 34.0, w - 32.0, 28.0)).apply {
            text = this@BannerViewController.text
            textColor = UIColor.whiteColor.colorWithAlphaComponent(0.8)
            font = UIFont.systemFontOfSize(13.0)
            numberOfLines = 2
            adjustsFontSizeToFitWidth = true
            minimumScaleFactor = 0.8
        })
        view.addSubview(card)
    }

    @ObjCAction
    fun tapped() = onTap()
}
