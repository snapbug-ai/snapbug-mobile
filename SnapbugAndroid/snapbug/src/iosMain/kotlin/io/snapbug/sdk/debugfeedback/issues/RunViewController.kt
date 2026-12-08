@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.issues

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.debugfeedback.flow.FlowChatClient
import io.snapbug.sdk.debugfeedback.flow.FlowManagerMessage
import io.snapbug.sdk.debugfeedback.flow.FlowRunState
import io.snapbug.sdk.debugfeedback.flow.FlowWaiting
import io.snapbug.sdk.debugfeedback.internal.SnapbugAccent
import io.snapbug.sdk.debugfeedback.internal.SnapbugError
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSSelectorFromString
import platform.UIKit.*

/**
 * Прогон Flow одного issue на iOS — пара Android-блока `FlowRunSection` в карточке задачи:
 * чего прогон ждёт от человека (вопросы, план, приёмка) и чат его менеджера. Логика вся в движке
 * на компьютере, экран перерисовывается по каждому снимку/дельте [FlowChatClient].
 */
internal class RunViewController(
    private val taskId: String,
    private val issueTitle: String,
    private val onBack: () -> Unit,
) : UIViewController(nibName = null, bundle = null) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var client: FlowChatClient? = null
    private var run: FlowRunState? = null
    private var notice: String? = null

    private lateinit var scrollView: UIScrollView
    private var backButton: UIButton? = null
    private var titleLabel: UILabel? = null

    /** Набранный текст полей по ключу: экран перестраивается на каждое обновление, ввод не теряем. */
    private val drafts = mutableMapOf<String, String>()
    /** Тег элемента → действие: у UIKit-кнопки нет замыкания. */
    private val tagged = mutableMapOf<Long, () -> Unit>()
    private val fieldKeys = mutableMapOf<Long, String>()

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor.systemBackgroundColor

        backButton = (UIButton.buttonWithType(UIButtonTypeSystem) as UIButton).apply {
            setTitle("←", forState = UIControlStateNormal)
            titleLabel?.font = UIFont.systemFontOfSize(28.0)
            addTarget(this@RunViewController, NSSelectorFromString("backTapped"), UIControlEventTouchUpInside)
        }.also { view.addSubview(it) }
        titleLabel = UILabel().apply {
            text = issueTitle
            font = UIFont.boldSystemFontOfSize(20.0)
            lineBreakMode = NSLineBreakByTruncatingTail
        }.also { view.addSubview(it) }
        scrollView = UIScrollView().also { view.addSubview(it) }

        val p = runCatching { Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class) }.getOrNull() ?: return
        val c = FlowChatClient({ method, body -> p.sendFlow(method, body) }, p.flowEvents, scope)
        client = c
        scope.launch { c.runs.collect { run = it[taskId]; render() } }
        scope.launch { c.errors.collect { notice = Strings.flowError(it); render() } }
        c.openRun(taskId)
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        val w = view.bounds.useContents { size.width }
        val h = view.bounds.useContents { size.height }
        val top = view.safeAreaInsets.useContents { top }
        backButton?.setFrame(CGRectMake(12.0, top + 8.0, 44.0, 44.0))
        titleLabel?.setFrame(CGRectMake(60.0, top + 8.0, w - 76.0, 44.0))
        scrollView.setFrame(CGRectMake(0.0, top + 60.0, w, h - top - 60.0))
        render()
    }

    private fun render() {
        if (!::scrollView.isInitialized) return
        scrollView.subviews.forEach { (it as? UIView)?.removeFromSuperview() }
        tagged.clear()
        fieldKeys.clear()
        val width = scrollView.bounds.useContents { size.width } - 32.0
        if (width <= 0.0) return
        var y = 12.0

        notice?.let { y = label(it, y, width, color = SnapbugError, size = 13.0) }
        val r = run
        if (r == null) {
            y = label(Strings.requestingStatus, y, width, color = UIColor.secondaryLabelColor)
        } else {
            y = label(flowStageLabel(flowStage(r.flowStatus)), y, width, color = UIColor.secondaryLabelColor, size = 13.0)
            r.waiting?.let { y = waiting(it, y, width) }
            y = manager(r, y + 12.0, width)
        }
        scrollView.setContentSize(CGSizeMake(width + 32.0, y + 24.0))
    }

    private fun waiting(w: FlowWaiting, top: Double, width: Double): Double {
        var y = label(
            when (w.gate) {
                "gate0" -> Strings.runQuestionsTitle
                "gate1" -> Strings.runPlanTitle
                "gate2" -> Strings.runAcceptTitle
                "limit" -> Strings.runLimitTitle
                else -> Strings.flowWaiting
            },
            top + 8.0, width, color = SnapbugAccent, bold = true,
        )
        w.message?.takeIf { it.isNotBlank() }?.let { y = label(it, y, width) }
        if (w.gate == "gate0" && w.questions.isNotEmpty()) {
            w.questions.forEachIndexed { i, q ->
                y = label(q.q, y + 4.0, width)
                q.options.forEach { option ->
                    y = button(option, y, width, outlined = true) { drafts["q$i"] = option; render() }
                }
                y = field("q$i", Strings.runAnswerHint, y, width)
            }
            y = button(Strings.runSendAnswers, y + 4.0, width, filled = true) {
                client?.answer(taskId, w.questions.mapIndexed { i, q -> q.q to drafts["q$i"].orEmpty() })
            }
            y = button(Strings.runSkip, y, width) { client?.answer(taskId, emptyList()) }
        } else {
            y = field("comment", Strings.runCommentHint, y, width)
            val comment = { drafts["comment"].orEmpty().trim() }
            y = if (w.gate == "limit") {
                button(Strings.runAcceptAsIs, y + 4.0, width, filled = true) { client?.gate(taskId, "accept", null) }
            } else {
                button(Strings.runApprove, y + 4.0, width, filled = true) { client?.gate(taskId, "approve", comment().ifBlank { null }) }
            }
            if (w.gate == "gate2") {
                y = button(Strings.runFix, y, width) { if (comment().isNotBlank()) client?.gate(taskId, "fix", comment()) }
            }
            y = button(Strings.runReject, y, width) { if (comment().isNotBlank()) client?.gate(taskId, "reject", comment()) }
        }
        return y
    }

    private fun manager(r: FlowRunState, top: Double, width: Double): Double {
        var y = label(Strings.managerTitle, top, width, bold = true)
        r.manager.forEach { y = managerMessage(it, y, width) }
        if (r.managerThinking) y = label(Strings.askAiThinking, y, width, color = UIColor.secondaryLabelColor, size = 13.0)
        y = field("manager", Strings.managerHint, y, width)
        y = button(Strings.a11ySend, y, width) {
            val text = drafts["manager"].orEmpty().trim()
            if (text.isNotEmpty() && run?.managerThinking != true) {
                client?.askManager(taskId, text)
                drafts["manager"] = ""
                render()
            }
        }
        return y
    }

    private fun managerMessage(m: FlowManagerMessage, top: Double, width: Double): Double {
        val prefix = if (m.fromUser) "› " else ""
        var y = label(prefix + m.text, top, width, color = if (m.error) SnapbugError else UIColor.labelColor)
        val action = m.action ?: return y
        (action.command ?: action.text)?.takeIf { it.isNotBlank() }?.let {
            y = label(it, y, width, color = UIColor.secondaryLabelColor, size = 13.0)
        }
        if (m.actionState == "proposed") {
            // Команда — shell на компьютере: с телефона её не запускаем (демон тоже откажет).
            y = if (action.kind == "command") {
                label(Strings.managerCommandOnComputer, y, width, color = UIColor.secondaryLabelColor, size = 13.0)
            } else {
                button(Strings.managerApply, y, width) { client?.resolveManager(taskId, m.id, true) }
            }
            y = button(Strings.managerDismiss, y, width) { client?.resolveManager(taskId, m.id, false) }
        }
        return y
    }

    private fun label(text: String, top: Double, width: Double, color: UIColor = UIColor.labelColor, size: Double = 15.0, bold: Boolean = false): Double {
        val l = UILabel().apply {
            this.text = text
            font = if (bold) UIFont.boldSystemFontOfSize(size + 1) else UIFont.systemFontOfSize(size)
            textColor = color
            numberOfLines = 0
        }
        val h = l.sizeThatFits(CGSizeMake(width, Double.MAX_VALUE)).useContents { height }
        l.setFrame(CGRectMake(16.0, top, width, h))
        scrollView.addSubview(l)
        return top + h + 8.0
    }

    private fun button(title: String, top: Double, width: Double, filled: Boolean = false, outlined: Boolean = false, onTap: () -> Unit): Double {
        val tag = tagged.size.toLong() + 1
        tagged[tag] = onTap
        val b = (UIButton.buttonWithType(UIButtonTypeSystem) as UIButton).apply {
            setTitle(title, forState = UIControlStateNormal)
            setTag(tag)
            layer.cornerRadius = 12.0
            if (filled) {
                backgroundColor = SnapbugAccent
                setTitleColor(UIColor.whiteColor, forState = UIControlStateNormal)
            } else if (outlined) {
                layer.borderWidth = 1.0
                layer.borderColor = SnapbugAccent.CGColor
            }
            addTarget(this@RunViewController, NSSelectorFromString("tapped:"), UIControlEventTouchUpInside)
            setFrame(CGRectMake(16.0, top, width, 40.0))
        }
        scrollView.addSubview(b)
        return top + 46.0
    }

    private fun field(key: String, placeholder: String, top: Double, width: Double): Double {
        val tag = 10_000L + fieldKeys.size
        fieldKeys[tag] = key
        val f = UITextField().apply {
            this.placeholder = placeholder
            text = drafts[key]
            borderStyle = UITextBorderStyle.UITextBorderStyleRoundedRect
            setTag(tag)
            addTarget(this@RunViewController, NSSelectorFromString("edited:"), UIControlEventEditingChanged)
            setFrame(CGRectMake(16.0, top, width, 40.0))
        }
        scrollView.addSubview(f)
        return top + 48.0
    }

    @ObjCAction
    fun tapped(sender: UIButton) {
        view.endEditing(true)
        tagged[sender.tag]?.invoke()
    }

    @ObjCAction
    fun edited(sender: UITextField) {
        fieldKeys[sender.tag]?.let { drafts[it] = sender.text.orEmpty() }
    }

    @ObjCAction
    fun backTapped() {
        dispose()
        onBack()
    }

    fun dispose() {
        scope.cancel()
        client = null
    }
}
