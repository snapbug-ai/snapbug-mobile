@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.internal

import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.debugfeedback.flow.FlowChatClient
import io.snapbug.sdk.debugfeedback.flow.FlowChatMessage
import io.snapbug.sdk.debugfeedback.flow.FlowChatState
import io.snapbug.sdk.debugfeedback.flow.FlowChatSummary
import io.snapbug.sdk.debugfeedback.flow.activity
import io.snapbug.sdk.debugfeedback.flow.displayText
import io.snapbug.sdk.debugfeedback.flow.firstMessageText
import io.snapbug.sdk.debugfeedback.flow.questionOptions
import io.snapbug.sdk.debugfeedback.overlay.isConnectedToDesktop
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSData
import platform.Foundation.NSSelectorFromString
import platform.Foundation.base64EncodedStringWithOptions
import platform.Foundation.dataWithContentsOfFile
import platform.UIKit.*

/**
 * iOS Ask AI, the counterpart of Android's `AskAiScreen`: the Flow chat on the computer
 * (the same one as "Chats" in Snapbug Fix), proxied by the daemon through [FlowChatClient].
 * The screen goes into the first message; the screenshot from the
 * annotation screen rides along with it once and then lives in the chat history.
 */
internal class AskAiViewController(
    private val screenNameProvider: () -> String?,
    private val screenshotPath: String?,
    private val onBack: () -> Unit,
) : UIViewController(nibName = null, bundle = null) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var client: FlowChatClient? = null
    private var chat: FlowChatState? = null
    private var chats: List<FlowChatSummary> = emptyList()
    private var notice: String? = null

    private lateinit var scrollView: UIScrollView
    private lateinit var chatsButton: UIButton
    private lateinit var stopButton: UIButton
    private lateinit var noticeLabel: UILabel
    private lateinit var inputField: UITextField
    private lateinit var sendButton: UIButton
    private lateinit var emptyLabel: UILabel
    private var backButton: UIButton? = null
    private var titleLabel: UILabel? = null

    private val keyboard by lazy { KeyboardInsetTracker(view) }

    private var attachedImageBase64: String? = null

    /** Voice input of the question; the text comes from the desktop. */
    private val dictation by lazy {
        IosFieldDictation(
            scope = scope,
            read = { inputField.text.orEmpty() },
            write = { text -> inputField.text = text },
            onMessage = { message ->
                notice = message
                render()
            },
        )
    }
    /** Answer options for the agent's question: button tag → text. */
    private val optionTexts = mutableMapOf<Long, String>()

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor.systemBackgroundColor

        buildChrome()
        attachScreenshotIfAny()
        connectClient()
    }

    private fun connectClient() {
        val p = runCatching { Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class) }.getOrNull() ?: return
        val c = FlowChatClient({ method, body -> p.sendFlow(method, body) }, p.flowEvents, scope)
        client = c
        scope.launch { c.chat.collect { chat = it; render() } }
        scope.launch { c.chats.collect { chats = it.orEmpty() } }
        scope.launch { c.errors.collect { notice = Strings.flowError(it); render() } }
        c.listChats()
    }

    private fun button(title: String, action: String, size: Double = 17.0): UIButton =
        (UIButton.buttonWithType(UIButtonTypeSystem) as UIButton).apply {
            setTitle(title, forState = UIControlStateNormal)
            titleLabel?.font = UIFont.systemFontOfSize(size)
            addTarget(
                target = this@AskAiViewController,
                action = NSSelectorFromString(action),
                forControlEvents = UIControlEventTouchUpInside,
            )
        }

    private fun buildChrome() {
        backButton = button("←", "backTapped", 28.0).also { view.addSubview(it) }

        titleLabel = UILabel().apply {
            text = Strings.menuAskAi
            font = UIFont.boldSystemFontOfSize(24.0)
        }.also { view.addSubview(it) }

        stopButton = button(Strings.askAiStop, "stopTapped").also { view.addSubview(it) }
        chatsButton = button(Strings.askAiHistory, "chatsTapped").also { view.addSubview(it) }

        noticeLabel = UILabel().apply {
            font = UIFont.systemFontOfSize(13.0)
            textColor = UIColor.systemRedColor
            numberOfLines = 2
        }
        view.addSubview(noticeLabel)

        emptyLabel = UILabel().apply {
            text = Strings.askAiEmptyHint
            font = UIFont.systemFontOfSize(15.0)
            textColor = UIColor.grayColor
            textAlignment = NSTextAlignmentCenter
            numberOfLines = 3
        }
        view.addSubview(emptyLabel)

        scrollView = UIScrollView().apply { showsVerticalScrollIndicator = true }
        view.addSubview(scrollView)

        inputField = UITextField().apply {
            placeholder = Strings.askAiPlaceholder
            borderStyle = UITextBorderStyle.UITextBorderStyleRoundedRect
            font = UIFont.systemFontOfSize(16.0)
        }
        view.addSubview(inputField)
        dictation.attach(inputField)

        sendButton = button("↑", "sendTapped", 22.0).apply {
            setTitleColor(UIColor.whiteColor, forState = UIControlStateNormal)
            backgroundColor = SnapbugAccent
            layer.cornerRadius = 24.0
        }
        view.addSubview(sendButton)
    }

    /**
     * Reading and encoding a multi-MB screenshot blocks, so it happens off the main thread;
     * the value is only needed once the user actually sends. Options `0u` = no line breaks,
     * matching Android's `Base64.NO_WRAP` so both platforms put the same bytes on the wire.
     */
    private fun attachScreenshotIfAny() {
        val path = screenshotPath ?: return
        scope.launch {
            attachedImageBase64 = withContext(Dispatchers.Default) {
                NSData.dataWithContentsOfFile(path)?.base64EncodedStringWithOptions(0u)
            }
        }
    }

    override fun viewWillAppear(animated: Boolean) {
        super.viewWillAppear(animated)
        keyboard.start()
    }

    override fun viewWillDisappear(animated: Boolean) {
        super.viewWillDisappear(animated)
        keyboard.stop()
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        val w = view.bounds.useContents { size.width }
        val h = view.bounds.useContents { size.height }
        val safeTop = view.safeAreaInsets.useContents { top }
        // The input bar rides on top of the keyboard while it is up.
        val safeBottom = maxOf(view.safeAreaInsets.useContents { bottom }, keyboard.inset)
        val pad = 16.0

        backButton?.setFrame(CGRectMake(pad, safeTop + 8.0, 44.0, 44.0))
        chatsButton.setFrame(CGRectMake(w - pad - 70.0, safeTop + 8.0, 70.0, 44.0))
        stopButton.setFrame(CGRectMake(w - pad - 70.0 - 100.0, safeTop + 8.0, 96.0, 44.0))
        titleLabel?.setFrame(CGRectMake(pad + 52.0, safeTop + 8.0, w - pad * 2 - 52.0 - 170.0, 44.0))
        noticeLabel.setFrame(CGRectMake(pad, safeTop + 56.0, w - pad * 2, 36.0))

        val bottomBarHeight = 56.0 + pad * 2
        val listTop = safeTop + 96.0
        val listHeight = h - listTop - bottomBarHeight - safeBottom
        scrollView.setFrame(CGRectMake(0.0, listTop, w, listHeight))
        emptyLabel.setFrame(CGRectMake(pad, listTop + listHeight / 2 - 40.0, w - pad * 2, 80.0))

        val y = h - safeBottom - bottomBarHeight
        inputField.setFrame(CGRectMake(pad, y, w - pad * 2 - 60.0, 48.0))
        sendButton.setFrame(CGRectMake(w - pad - 48.0, y, 48.0, 48.0))

        render()
    }

    private fun render() {
        if (!::scrollView.isInitialized) return
        val c = chat
        val readOnly = c?.edits == true
        noticeLabel.text = if (readOnly) Strings.flowChatWithEdits else notice
        stopButton.setHidden(c?.busy != true)
        inputField.setEnabled(!readOnly)
        sendButton.setEnabled(!readOnly)

        val messages = c?.messages.orEmpty()
        emptyLabel.setHidden(messages.isNotEmpty())
        scrollView.subviews.forEach { (it as? UIView)?.removeFromSuperview() }
        optionTexts.clear()

        val w = scrollView.bounds.useContents { size.width }
        if (w <= 0.0) return
        val pad = 16.0
        val maxBubbleWidth = w * 0.78
        var y = pad

        messages.forEach { message ->
            y = renderBubble(message, w, pad, maxBubbleWidth, y)
            message.questionOptions().forEach { option ->
                val tag = optionTexts.size.toLong() + 1
                optionTexts[tag] = option
                val b = button(option, "optionTapped:", 15.0).apply {
                    setTag(tag)
                    layer.borderWidth = 1.0
                    layer.borderColor = SnapbugAccent.CGColor
                    layer.cornerRadius = 14.0
                }
                val height = wrapTitle(b, maxBubbleWidth, minHeight = 36.0)
                b.setFrame(CGRectMake(pad, y, maxBubbleWidth, height))
                scrollView.addSubview(b)
                y += height + 6.0
            }
        }

        scrollView.setContentSize(platform.CoreGraphics.CGSizeMake(w, y + pad))
        val visible = scrollView.bounds.useContents { size.height }
        if (y > visible) {
            scrollView.setContentOffset(platform.CoreGraphics.CGPointMake(0.0, y + pad - visible), animated = true)
        }
    }

    private fun renderBubble(message: FlowChatMessage, w: Double, pad: Double, maxBubbleWidth: Double, top: Double): Double {
        val body = message.displayText()
        val text = when {
            body.isNotBlank() -> listOfNotNull(body, message.activity()).joinToString("\n")
            message.pending -> message.activity() ?: Strings.askAiThinking
            else -> "…"
        }
        val label = UILabel().apply {
            this.text = text
            font = UIFont.systemFontOfSize(16.0)
            numberOfLines = 0
            textColor = when {
                message.fromUser -> UIColor.whiteColor
                message.error != null && message.text.isBlank() -> UIColor.systemRedColor
                else -> UIColor.labelColor
            }
        }
        val size = label.sizeThatFits(platform.CoreGraphics.CGSizeMake(maxBubbleWidth - 24.0, Double.MAX_VALUE))
        val textW = size.useContents { width }
        val textH = size.useContents { height }
        val bubbleW = textW + 24.0
        val bubbleH = textH + 20.0
        val x = if (message.fromUser) w - pad - bubbleW else pad

        val bubble = UIView(frame = CGRectMake(x, top, bubbleW, bubbleH)).apply {
            backgroundColor = if (message.fromUser) SnapbugAccent else UIColor.systemGray5Color
            layer.cornerRadius = 16.0
        }
        label.setFrame(CGRectMake(12.0, 10.0, textW, textH))
        bubble.addSubview(label)
        scrollView.addSubview(bubble)
        return top + bubbleH + 10.0
    }

    private fun send(text: String) {
        if (text.isEmpty()) return
        view.endEditing(true)
        if (!isConnectedToDesktop()) {
            presentAlert(Strings.notConnected)
            return
        }
        val c = client ?: run {
            presentAlert(Strings.notInitialized)
            return
        }
        notice = null
        val first = chat?.messages.isNullOrEmpty()
        c.send(if (first) firstMessageText(text, screenNameProvider()) else text, attachedImageBase64)
        attachedImageBase64 = null
        render()
    }

    @ObjCAction
    fun sendTapped() {
        // Text dictated live so far is sent as shown.
        dictation.stopKeepingShownText()
        val question = (inputField.text ?: "").trim()
        inputField.text = ""
        send(question)
    }

    @ObjCAction
    fun optionTapped(sender: UIButton) {
        optionTexts[sender.tag]?.let(::send)
    }

    @ObjCAction
    fun stopTapped() {
        client?.stop()
    }

    @ObjCAction
    fun chatsTapped() {
        val sheet = UIAlertController.alertControllerWithTitle(
            null, message = null, preferredStyle = UIAlertControllerStyleActionSheet,
        )
        sheet.addAction(UIAlertAction.actionWithTitle(Strings.askAiNewChat, style = UIAlertActionStyleDefault) { _ -> open(null) })
        chats.take(CHATS_LIMIT).forEach { summary ->
            sheet.addAction(UIAlertAction.actionWithTitle(summary.title, style = UIAlertActionStyleDefault) { _ -> open(summary.id) })
        }
        sheet.addAction(UIAlertAction.actionWithTitle(Strings.cancel, style = UIAlertActionStyleCancel, handler = null))
        sheet.popoverPresentationController?.sourceView = chatsButton
        presentViewController(sheet, animated = true, completion = null)
    }

    private fun open(chatId: String?) {
        notice = null
        client?.openChat(chatId)
        client?.listChats()
        render()
    }

    @ObjCAction
    fun backTapped() {
        dispose()
        onBack()
    }

    /**
     * Stops the collectors and drops the attached screenshot. Must run on every dismissal
     * path, not just the back button: the flow streams never complete, so a VC dropped
     * with live collectors keeps itself, its view tree and a multi-MB base64 string forever.
     */
    fun dispose() {
        keyboard.stop()
        if (::inputField.isInitialized) dictation.discard()
        scope.cancel()
        client = null
        attachedImageBase64 = null
    }

    private fun presentAlert(message: String) {
        val alert = UIAlertController.alertControllerWithTitle(
            null, message = message, preferredStyle = UIAlertControllerStyleAlert,
        )
        alert.addAction(UIAlertAction.actionWithTitle("OK", style = UIAlertActionStyleDefault, handler = null))
        presentViewController(alert, animated = true, completion = null)
    }
}

/** Long chat lists would make the sheet unusable. */
private const val CHATS_LIMIT = 20
