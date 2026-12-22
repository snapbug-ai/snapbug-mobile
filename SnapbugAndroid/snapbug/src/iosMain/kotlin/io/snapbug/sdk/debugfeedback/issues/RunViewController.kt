@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.issues

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.debugfeedback.flow.FlowChatClient
import io.snapbug.sdk.debugfeedback.flow.FlowManagerMessage
import io.snapbug.sdk.debugfeedback.flow.FlowRunState
import io.snapbug.sdk.debugfeedback.flow.FlowWaiting
import io.snapbug.sdk.debugfeedback.flow.ProjectRef
import io.snapbug.sdk.debugfeedback.internal.SnapbugAccent
import io.snapbug.sdk.debugfeedback.internal.SnapbugError
import io.snapbug.sdk.debugfeedback.internal.KeyboardInsetTracker
import io.snapbug.sdk.debugfeedback.internal.IosFieldDictation
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.internal.wrapTitle
import io.snapbug.sdk.debugfeedback.reports.reportAutopilot
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import io.snapbug.sdk.plugins.debugfeedback.TaskDetail
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSSelectorFromString
import platform.UIKit.UIAlertAction
import platform.UIKit.UIAlertActionStyleCancel
import platform.UIKit.UIAlertActionStyleDefault
import platform.UIKit.UIAlertController
import platform.UIKit.UIAlertControllerStyleActionSheet
import platform.UIKit.*

/**
 * The Flow run of a single issue on iOS (counterpart of Android `FlowRunSection`): what the run
 * expects from a human (questions, plan, acceptance) and its chat. All logic runs on the computer;
 * the screen redraws on every [FlowChatClient] snapshot/delta.
 *
 * Chat layout, as on Android: the manager's message field is pinned at the bottom and rides the
 * keyboard; under it a one-line analysis log strip opens upward. The inspector's analysis
 * (title, transcript, steps, QA notes, changes) is a collapsible block in the scroll.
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
    private var autopilot = reportAutopilot.isEnabled()

    private var detail: TaskDetail? = null
    private var projects: List<ProjectRef>? = null
    /** Project picked on this screen, shown at once; dropped when the desktop refuses or confirms it. */
    private var pickedProject: ProjectRef? = null
    private var projectNotice: String? = null
    private var analysisOpen = true
    private var logOpen = false
    private val keyboard by lazy { KeyboardInsetTracker(view) { revealFocusedField() } }
    /** Width the scroll content was last built for: a relayout (keyboard) must not rebuild fields being typed in. */
    private var renderedWidth = -1.0

    private lateinit var scrollView: UIScrollView
    private lateinit var composer: UIView
    private lateinit var composerField: UITextField
    private lateinit var sendButton: UIButton
    private lateinit var logStrip: UIView
    private lateinit var logHeader: UIButton
    private lateinit var logTitleLabel: UILabel
    private lateinit var logPreview: UILabel
    private lateinit var logChevron: UIImageView
    private lateinit var logText: UITextView
    private var backButton: UIButton? = null
    private var titleLabel: UILabel? = null

    /** Typed field text by key: the screen is rebuilt on every update, so input isn't lost. */
    private val drafts = mutableMapOf<String, String>()
    /** Element tag → action: a UIKit button has no closure. */
    private val tagged = mutableMapOf<Long, () -> Unit>()
    private val fieldKeys = mutableMapOf<Long, String>()
    /** Voice input per draft key ("manager" = the composer); fields are rebuilt, their mic follows the key. */
    private val dictations = mutableMapOf<String, IosFieldDictation>()

    private fun dictation(key: String): IosFieldDictation = dictations.getOrPut(key) {
        IosFieldDictation(
            scope = scope,
            read = { drafts[key].orEmpty() },
            write = { text ->
                drafts[key] = text
                textField(key)?.text = text
            },
            onMessage = { message ->
                notice = message
                render()
            },
        )
    }

    private fun textField(key: String): UITextField? =
        if (key == MANAGER_KEY) {
            composerField
        } else {
            fieldKeys.entries.firstOrNull { it.value == key }?.let { scrollView.viewWithTag(it.key) as? UITextField }
        }

    /** Before an answer goes out: recordings stop, dictated text stays as shown. */
    private fun settleDictation(vararg keys: String) {
        keys.forEach { dictations[it]?.stopKeepingShownText() }
    }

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
        scrollView = UIScrollView().apply {
            keyboardDismissMode = UIScrollViewKeyboardDismissMode.UIScrollViewKeyboardDismissModeInteractive
        }.also { view.addSubview(it) }
        buildComposer()
        buildLogStrip()

        val p = runCatching { Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class) }.getOrNull() ?: return
        val c = FlowChatClient({ method, body -> p.sendFlow(method, body) }, p.flowEvents, scope)
        client = c
        scope.launch { c.runs.collect { run = it[taskId]; refresh() } }
        scope.launch { c.errors.collect { notice = Strings.flowError(it); refresh() } }
        scope.launch { c.projects.collect { projects = it; refresh() } }
        scope.launch {
            c.projectMoves.collect { move ->
                if (move.taskId != taskId) return@collect
                if (move.ok) {
                    projectNotice = null
                    p.requestTaskDetail(taskId)
                    // The run is now looked up in the new project: an earlier "not found" no longer holds.
                    notice = null
                    c.openRun(taskId)
                } else if (move.projectId == pickedProject?.id) {
                    // A late refusal of an earlier pick must not undo the current one.
                    pickedProject = null
                    projectNotice = move.error?.let { Strings.flowError(it) } ?: Strings.projectMoveFailed
                }
                refresh()
            }
        }
        c.openRun(taskId)
        c.listProjects()
        // The analysis (and its log) comes from the inspector; one request per open screen.
        scope.launch {
            p.taskDetail.collect { d ->
                if (d == null || d.taskId == taskId) {
                    detail = d
                    // The desktop's detail now carries the new project: drop the optimistic value.
                    if (pickedProject != null && d?.projectId == pickedProject?.id) pickedProject = null
                    refresh()
                }
            }
        }
        p.requestTaskDetail(taskId)
    }

    override fun viewWillAppear(animated: Boolean) {
        super.viewWillAppear(animated)
        keyboard.start()
    }

    override fun viewWillDisappear(animated: Boolean) {
        super.viewWillDisappear(animated)
        keyboard.stop()
    }

    private fun buildComposer() {
        composer = UIView().apply {
            backgroundColor = UIColor.systemBackgroundColor
            hidden = true
        }.also { view.addSubview(it) }
        UIView().apply {
            backgroundColor = UIColor.separatorColor
            setTag(HAIRLINE_TAG)
        }.also { composer.addSubview(it) }
        composerField = UITextField().apply {
            placeholder = Strings.managerHint
            borderStyle = UITextBorderStyle.UITextBorderStyleRoundedRect
            returnKeyType = UIReturnKeyType.UIReturnKeySend
            addTarget(this@RunViewController, NSSelectorFromString("composerEdited:"), UIControlEventEditingChanged)
            addTarget(this@RunViewController, NSSelectorFromString("sendTapped"), UIControlEventEditingDidEndOnExit)
        }.also { composer.addSubview(it) }
        dictation(MANAGER_KEY).attach(composerField)
        sendButton = (UIButton.buttonWithType(UIButtonTypeSystem) as UIButton).apply {
            setImage(UIImage.systemImageNamed("paperplane.fill"), forState = UIControlStateNormal)
            tintColor = SnapbugAccent
            accessibilityLabel = Strings.a11ySend
            addTarget(this@RunViewController, NSSelectorFromString("sendTapped"), UIControlEventTouchUpInside)
        }.also { composer.addSubview(it) }
    }

    private fun buildLogStrip() {
        logStrip = UIView().apply {
            backgroundColor = UIColor.secondarySystemBackgroundColor
            clipsToBounds = true
            hidden = true
        }.also { view.addSubview(it) }
        logText = UITextView().apply {
            setEditable(false)
            backgroundColor = UIColor.clearColor
            font = UIFont.monospacedSystemFontOfSize(12.0, weight = UIFontWeightRegular)
            textColor = UIColor.secondaryLabelColor
            hidden = true
        }.also { logStrip.addSubview(it) }
        logHeader = (UIButton.buttonWithType(UIButtonTypeCustom) as UIButton).apply {
            addTarget(this@RunViewController, NSSelectorFromString("logTapped"), UIControlEventTouchUpInside)
        }.also { logStrip.addSubview(it) }
        logTitleLabel = UILabel().apply {
            text = Strings.logTitle
            font = UIFont.boldSystemFontOfSize(13.0)
            textColor = UIColor.secondaryLabelColor
            userInteractionEnabled = false
        }.also { logHeader.addSubview(it) }
        logPreview = UILabel().apply {
            font = UIFont.monospacedSystemFontOfSize(12.0, weight = UIFontWeightRegular)
            textColor = UIColor.tertiaryLabelColor
            lineBreakMode = NSLineBreakByTruncatingTail
            userInteractionEnabled = false
        }.also { logHeader.addSubview(it) }
        logChevron = UIImageView().apply {
            tintColor = UIColor.secondaryLabelColor
            contentMode = UIViewContentMode.UIViewContentModeScaleAspectFit
            userInteractionEnabled = false
        }.also { logHeader.addSubview(it) }
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        val w = view.bounds.useContents { size.width }
        val h = view.bounds.useContents { size.height }
        val top = view.safeAreaInsets.useContents { top }
        val safeBottom = view.safeAreaInsets.useContents { bottom }
        backButton?.setFrame(CGRectMake(12.0, top + 8.0, 44.0, 44.0))
        titleLabel?.setFrame(CGRectMake(60.0, top + 8.0, w - 76.0, 44.0))

        // Bottom up: keyboard (or home indicator), log strip, composer; the scroll takes the rest.
        val keyboardOpen = keyboard.inset > 0.0
        var bottom = h - maxOf(keyboard.inset, safeBottom)
        val log = analysisLog()
        if (log != null) {
            val bodyHeight = if (logOpen) logBodyHeight(w) else 0.0
            // Under the home indicator the strip's own colour continues to the edge.
            val tail = if (keyboardOpen) 0.0 else safeBottom
            val stripHeight = LOG_STRIP_HEIGHT + bodyHeight
            logStrip.setFrame(CGRectMake(0.0, bottom - stripHeight, w, stripHeight + tail))
            logText.setFrame(CGRectMake(12.0, 0.0, w - 24.0, bodyHeight))
            logHeader.setFrame(CGRectMake(0.0, bodyHeight, w, LOG_STRIP_HEIGHT))
            logTitleLabel.sizeToFit()
            val titleWidth = logTitleLabel.bounds.useContents { size.width }
            logTitleLabel.setFrame(CGRectMake(16.0, 0.0, titleWidth, LOG_STRIP_HEIGHT))
            logChevron.setFrame(CGRectMake(w - 36.0, (LOG_STRIP_HEIGHT - 16.0) / 2, 20.0, 16.0))
            logPreview.setFrame(CGRectMake(24.0 + titleWidth, 0.0, w - 68.0 - titleWidth, LOG_STRIP_HEIGHT))
            bottom -= stripHeight
        }
        if (!composer.hidden) {
            val composerHeight = COMPOSER_HEIGHT
            composer.setFrame(CGRectMake(0.0, bottom - composerHeight, w, composerHeight + if (log == null && !keyboardOpen) safeBottom else 0.0))
            composer.viewWithTag(HAIRLINE_TAG)?.setFrame(CGRectMake(0.0, 0.0, w, 0.5))
            composerField.setFrame(CGRectMake(16.0, 8.0, w - 76.0, 40.0))
            sendButton.setFrame(CGRectMake(w - 52.0, 8.0, 40.0, 40.0))
            bottom -= composerHeight
        }
        scrollView.setFrame(CGRectMake(0.0, top + 60.0, w, bottom - top - 60.0))
        if (scrollView.bounds.useContents { size.width } != renderedWidth) render()
    }

    private fun analysisLog(): String? = detail?.log?.takeIf { it.isNotBlank() }

    private fun logBodyHeight(width: Double): Double {
        val fits = logText.sizeThatFits(CGSizeMake(width - 24.0, Double.MAX_VALUE)).useContents { height }
        return minOf(fits, LOG_MAX_HEIGHT)
    }

    /** New data: update the pinned views, rebuild the scroll, lay out again. */
    private fun refresh() {
        if (!::scrollView.isInitialized) return
        val r = run
        composer.hidden = r == null
        composerField.enabled = r?.managerThinking != true
        sendButton.enabled = r?.managerThinking != true
        val log = analysisLog()
        logStrip.hidden = log == null
        if (log != null) {
            logText.text = log
            logText.hidden = !logOpen
            logPreview.text = if (logOpen) "" else log.trimEnd().substringAfterLast('\n')
            logChevron.image = UIImage.systemImageNamed(if (logOpen) "chevron.down" else "chevron.up")
            logHeader.accessibilityLabel = if (logOpen) Strings.a11yCollapse else Strings.a11yExpand
        }
        render()
        view.setNeedsLayout()
    }

    private fun render() {
        if (!::scrollView.isInitialized) return
        // Every snapshot rebuilds the scroll; the answer being typed keeps its focus and keyboard.
        val focusedKey = focusedField()?.let { fieldKeys[it.tag] }
        scrollView.subviews.forEach { (it as? UIView)?.removeFromSuperview() }
        tagged.clear()
        fieldKeys.clear()
        val fullWidth = scrollView.bounds.useContents { size.width }
        val width = fullWidth - 32.0
        if (width <= 0.0) return
        renderedWidth = fullWidth
        var y = 12.0

        notice?.let { y = label(it, y, width, color = SnapbugError, size = 13.0) }
        val r = run
        // Only once the desktop answered projectList: an older desktop without the feature shows no row.
        if (projects != null && (r != null || detail != null)) y = projectRow(r?.flowStatus ?: detail?.flowStatus, y, width)
        if (r == null) {
            y = label(Strings.requestingStatus, y, width, color = UIColor.secondaryLabelColor)
        } else {
            y = label(flowStageLabel(flowStage(r.flowStatus)), y, width, color = UIColor.secondaryLabelColor, size = 13.0)
            // Questions / plan / accept need an answer: above the folded text, never folded.
            r.waiting?.let { y = waiting(it, y, width) }
            if (r.canStartFix) y = startFix(y, width)
        }
        detail?.let { y = analysis(it, y + 8.0, width) }
        if (r != null) y = manager(r, y + 12.0, width)
        scrollView.setContentSize(CGSizeMake(fullWidth, y + 24.0))
        if (focusedKey != null) {
            fieldKeys.entries.firstOrNull { it.value == focusedKey }
                ?.let { scrollView.viewWithTag(it.key) }
                ?.becomeFirstResponder()
        }
    }

    /** "Project: <name>" row; tappable while no run has started, otherwise a read-only label with the reason. */
    private fun projectRow(flowStatus: String?, top: Double, width: Double): Double {
        val name = currentProjectLabel(pickedProject, detail?.projectId, detail?.projectName) ?: Strings.projectNotDetermined
        val text = "${Strings.projectLabel}: $name"
        val list = projects
        var y = if (projectChangeable(flowStatus) && !list.isNullOrEmpty()) {
            button(text + "  ▾", top, width, alignLeft = true) { showProjectMenu(list) }
        } else {
            label(text, top, width, bold = true)
        }
        if (!projectChangeable(flowStatus)) {
            y = label(Strings.projectLocked, y, width, color = UIColor.secondaryLabelColor, size = 13.0)
        }
        projectNotice?.let { y = label(it, y, width, color = SnapbugError, size = 13.0) }
        return y
    }

    private fun showProjectMenu(list: List<ProjectRef>) {
        val sheet = UIAlertController.alertControllerWithTitle(
            Strings.projectLabel, message = null, preferredStyle = UIAlertControllerStyleActionSheet,
        )
        list.forEach { p ->
            sheet.addAction(UIAlertAction.actionWithTitle(p.label, style = UIAlertActionStyleDefault) { _ -> pickProject(p) })
        }
        sheet.addAction(UIAlertAction.actionWithTitle(Strings.cancel, style = UIAlertActionStyleCancel, handler = null))
        // iPad shows action sheets as popovers: anchor at the bottom centre, no arrow.
        sheet.popoverPresentationController?.apply {
            sourceView = view
            sourceRect = view.bounds.useContents { CGRectMake(origin.x + size.width / 2, origin.y + size.height, 0.0, 0.0) }
            permittedArrowDirections = 0u
        }
        presentViewController(sheet, animated = true, completion = null)
    }

    private fun pickProject(p: ProjectRef) {
        if (p.id == (pickedProject?.id ?: detail?.projectId)) return
        projectNotice = null
        pickedProject = p
        client?.setProject(taskId, p.id)
        refresh()
    }

    private fun focusedField(): UITextField? =
        scrollView.subviews.firstOrNull { (it as? UITextField)?.isFirstResponder() == true } as? UITextField

    /** Answer fields live in the scroll, which shrinks above the keyboard: keep the focused one in view. */
    private fun revealFocusedField() {
        val field = focusedField() ?: return
        val f = field.frame.useContents { CGRectMake(origin.x, origin.y - 12.0, size.width, size.height + 24.0) }
        scrollView.scrollRectToVisible(f, animated = true)
    }

    /** The inspector's analysis, folded under a header (open by default, like Android). */
    private fun analysis(d: TaskDetail, top: Double, width: Double): Double {
        var y = button(
            (if (analysisOpen) "▾ " else "▸ ") + Strings.inspectorStatusTitle,
            top, width, alignLeft = true,
        ) {
            analysisOpen = !analysisOpen
            render()
        }
        if (!analysisOpen) return y
        y = label(flowStageLabel(flowStage(d.flowStatus)), y, width, color = UIColor.secondaryLabelColor, size = 13.0)
        d.title?.takeIf { it.isNotBlank() }?.let { y = label(it, y, width, bold = true) }
        if (d.description.isNotBlank()) y = label(d.description, y, width)
        d.transcript?.takeIf { it.isNotBlank() }?.let {
            y = label(Strings.transcriptTitle, y, width, bold = true, size = 13.0)
            y = label(it, y, width, size = 13.0)
        }
        if (d.stepsToReproduce.isNotBlank()) {
            y = label(Strings.stepsToReproduceTitle, y, width, bold = true, size = 13.0)
            y = label(d.stepsToReproduce, y, width, size = 13.0)
        }
        d.qaNotes?.takeIf { it.isNotBlank() }?.let {
            y = label(Strings.qaNotesTitle, y, width, bold = true, size = 13.0)
            y = label(it, y, width, size = 13.0)
        }
        if (d.diffSummary.isNotBlank()) {
            y = label(Strings.changesTitle, y, width, bold = true, size = 13.0)
            y = label(d.diffSummary, y, width, size = 13.0)
        }
        return y
    }

    /** «Починить» / «Отклонить» with the Autopilot switch, as in the desktop inbox. */
    private fun startFix(top: Double, width: Double): Double {
        var y = label(Strings.runStartTitle, top + 8.0, width, color = SnapbugAccent, bold = true)
        y = label(Strings.runStartHint, y, width, color = UIColor.secondaryLabelColor, size = 13.0)
        val toggle = UISwitch().apply {
            on = autopilot
            onTintColor = SnapbugAccent
            addTarget(this@RunViewController, NSSelectorFromString("autopilotChanged:"), UIControlEventValueChanged)
        }
        val switchWidth = toggle.intrinsicContentSize.useContents { this.width }
        val switchHeight = toggle.intrinsicContentSize.useContents { height }
        label(Strings.autopilot, y + 6.0, width - switchWidth - 8.0)
        toggle.setFrame(CGRectMake(16.0 + width - switchWidth, y + 4.0, switchWidth, switchHeight))
        scrollView.addSubview(toggle)
        y += switchHeight + 8.0
        y = button(Strings.runStart, y + 4.0, width, filled = true) {
            notice = null
            reportAutopilot.setEnabled(autopilot)
            client?.startFix(taskId, autopilot)
        }
        y = button(Strings.runDismiss, y, width) {
            notice = null
            client?.dismiss(taskId)
        }
        return y
    }

    @ObjCAction
    fun autopilotChanged(sender: UISwitch) {
        autopilot = sender.on
    }

    private fun waiting(w: FlowWaiting, top: Double, width: Double): Double {
        var y = label(
            when (w.gate) {
                "gate0" -> Strings.runQuestionsTitle
                "gate1" -> Strings.runPlanTitle
                "gate2" -> Strings.runAcceptTitle
                "limit" -> Strings.runLimitTitle
                "command" -> Strings.runCommandTitle
                else -> Strings.flowWaiting
            },
            top + 8.0, width, color = SnapbugAccent, bold = true,
        )
        w.message?.takeIf { it.isNotBlank() }?.let { y = label(it, y, width) }
        if (w.gate == "command") {
            // Not a gate: the fix is applied on the computer, the phone only shows it.
            y = label(Strings.runCommandHint, y, width, color = UIColor.secondaryLabelColor, size = 13.0)
        } else if (w.gate == "gate0" && w.questions.isNotEmpty()) {
            w.questions.forEachIndexed { i, q ->
                y = label(q.q, y + 4.0, width)
                q.options.forEach { option ->
                    y = button(option, y, width, outlined = true, wrap = true) { drafts["q$i"] = option; render() }
                }
                y = field("q$i", Strings.runAnswerHint, y, width)
            }
            val answerKeys = Array(w.questions.size) { "q$it" }
            y = button(Strings.runSendAnswers, y + 4.0, width, filled = true) {
                settleDictation(*answerKeys)
                client?.answer(taskId, w.questions.mapIndexed { i, q -> q.q to drafts["q$i"].orEmpty() })
            }
            y = button(Strings.runSkip, y, width) {
                answerKeys.forEach { dictations[it]?.discard() }
                client?.answer(taskId, emptyList())
            }
        } else {
            y = field("comment", Strings.runCommentHint, y, width)
            val comment = {
                settleDictation("comment")
                drafts["comment"].orEmpty().trim()
            }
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
            // A command or config fix runs shell on the computer: never run it from the phone (the desktop refuses too).
            y = if (action.kind == "command" || action.kind == "config") {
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

    private fun button(
        title: String,
        top: Double,
        width: Double,
        filled: Boolean = false,
        outlined: Boolean = false,
        alignLeft: Boolean = false,
        wrap: Boolean = false,
        onTap: () -> Unit,
    ): Double {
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
            if (alignLeft) {
                contentHorizontalAlignment = UIControlContentHorizontalAlignmentLeft
                titleLabel?.font = UIFont.boldSystemFontOfSize(16.0)
                setTitleColor(UIColor.labelColor, forState = UIControlStateNormal)
            }
            addTarget(this@RunViewController, NSSelectorFromString("tapped:"), UIControlEventTouchUpInside)
        }
        val height = if (wrap) wrapTitle(b, width) else 40.0
        b.setFrame(CGRectMake(16.0, top, width, height))
        scrollView.addSubview(b)
        return top + height + 6.0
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
            // Keyboard already up (moving between answers): no keyboard event will scroll for us.
            addTarget(this@RunViewController, NSSelectorFromString("fieldBegan:"), UIControlEventEditingDidBegin)
            setFrame(CGRectMake(16.0, top, width, 40.0))
        }
        dictation(key).attach(f)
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
    fun fieldBegan(sender: UITextField) {
        if (keyboard.inset > 0.0) revealFocusedField()
    }

    @ObjCAction
    fun composerEdited(sender: UITextField) {
        drafts[MANAGER_KEY] = sender.text.orEmpty()
    }

    @ObjCAction
    fun sendTapped() {
        settleDictation(MANAGER_KEY)
        val text = drafts[MANAGER_KEY].orEmpty().trim()
        if (text.isEmpty() || run?.managerThinking == true) return
        view.endEditing(true)
        client?.askManager(taskId, text)
        drafts[MANAGER_KEY] = ""
        composerField.text = ""
    }

    @ObjCAction
    fun logTapped() {
        logOpen = !logOpen
        refresh()
        if (logOpen) {
            // A log is read from its tail.
            view.layoutIfNeeded()
            val overflow = logText.contentSize.useContents { height } - logText.bounds.useContents { size.height }
            if (overflow > 0) logText.setContentOffset(CGPointMake(0.0, overflow), animated = false)
        }
    }

    @ObjCAction
    fun backTapped() {
        dispose()
        onBack()
    }

    fun dispose() {
        dictations.values.forEach { it.discard() }
        dictations.clear()
        scope.cancel()
        client = null
        runCatching { Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class) }.getOrNull()?.clearTaskDetail()
    }
}

private const val COMPOSER_HEIGHT = 56.0
private const val MANAGER_KEY = "manager"
private const val LOG_STRIP_HEIGHT = 36.0
private const val LOG_MAX_HEIGHT = 240.0
private const val HAIRLINE_TAG = 77_001L
