@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.internal

import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSSelectorFromString
import platform.UIKit.*

/**
 * iOS twin of Android's `RoomCodeActivity` dialog.
 *
 * Deliberately mirrors it element for element — numbered setup steps with the tappable
 * `snapbug.ai/get` link, six single-digit cells over one hidden field, a "scan QR"
 * shortcut, and Cancel/Connect where Connect only lights up on a full six-digit code.
 * The sixth digit connects on its own; Connect stays as the way back after a failed
 * attempt. There is no environment switch: the SDK finds the relay holding the code.
 *
 * With a project key ([lobbyStatus] ≠ null) the phone pairs itself through the team lobby: the
 * setup steps give way to that status, the code is a fallback, and [onForgetManual] (set while a
 * code pairing is in force) hands the phone back to the lobby.
 */
internal class RoomCodeViewController(
    private val onScanQr: () -> Unit,
    private val onConnect: (code: String) -> Unit,
    private val onCancel: () -> Unit,
    private val lobbyStatus: String? = null,
    private val onForgetManual: (() -> Unit)? = null,
) : UIViewController(nibName = null, bundle = null), UITextFieldDelegateProtocol {

    private lateinit var card: UIView
    private lateinit var hiddenField: UITextField
    private lateinit var connectButton: UIButton
    private val digitLabels = mutableListOf<UILabel>()

    private var code: String = ""
    private val keyboard by lazy { KeyboardInsetTracker(view) }

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor.blackColor.colorWithAlphaComponent(0.45)

        card = UIView().apply {
            backgroundColor = UIColor.colorWithRed(0.898, green = 0.914, blue = 0.937, alpha = 1.0)
            layer.cornerRadius = 28.0
            layer.shadowColor = UIColor.blackColor.CGColor
            layer.shadowOpacity = 0.25f
            layer.shadowOffset = CGSizeMake(0.0, 6.0)
            layer.shadowRadius = 18.0
        }
        view.addSubview(card)

        buildContent()

        // Tapping the dimmed backdrop cancels, like tapping outside Android's AlertDialog.
        view.addGestureRecognizer(
            UITapGestureRecognizer(target = this, action = NSSelectorFromString("backdropTapped:")),
        )
    }

    private fun buildContent() {
        val title = UILabel().apply {
            text = Strings.roomCodeTitle
            font = UIFont.boldSystemFontOfSize(28.0)
            textColor = UIColor.blackColor
            numberOfLines = 2
        }
        card.addSubview(title)
        titleLabel = title

        val intro = UILabel().apply {
            text = if (lobbyStatus != null) Strings.lobbyIntro else Strings.connectSetupIntro
            font = UIFont.systemFontOfSize(15.0)
            textColor = UIColor.darkGrayColor
            numberOfLines = 2
        }
        card.addSubview(intro)
        introLabel = intro

        stepLabels.clear()
        if (lobbyStatus != null) {
            statusLabel = UILabel().apply {
                text = lobbyStatus
                font = UIFont.systemFontOfSize(15.0)
                textColor = UIColor.blackColor
                numberOfLines = 3
            }.also(card::addSubview)
            onForgetManual?.let {
                forgetButton = (UIButton.buttonWithType(UIButtonTypeSystem) as UIButton).apply {
                    setTitle(Strings.lobbyForgetManual, forState = UIControlStateNormal)
                    setTitleColor(SnapbugAccent, forState = UIControlStateNormal)
                    titleLabel?.font = UIFont.systemFontOfSize(17.0)
                    addTarget(
                        target = this@RoomCodeViewController,
                        action = NSSelectorFromString("forgetTapped"),
                        forControlEvents = UIControlEventTouchUpInside,
                    )
                }.also(card::addSubview)
            }
            manualHintLabel = UILabel().apply {
                text = Strings.lobbyManualHint
                font = UIFont.systemFontOfSize(13.0)
                textColor = UIColor.darkGrayColor
            }.also(card::addSubview)
        }
        (if (lobbyStatus != null) emptyList() else listOf(
            Strings.connectSetupStep1 + " — " + Strings.connectGetUrl,
            Strings.connectSetupStep2,
            Strings.connectSetupStep3,
        )).forEachIndexed { index, text ->
            val bullet = UILabel().apply {
                this.text = "${index + 1}"
                font = UIFont.boldSystemFontOfSize(13.0)
                textColor = UIColor.whiteColor
                textAlignment = NSTextAlignmentCenter
                backgroundColor = SnapbugAccent
                layer.cornerRadius = 13.0
                clipsToBounds = true
            }
            val label = UILabel().apply {
                this.text = text
                font = UIFont.systemFontOfSize(15.0)
                // Step 1 carries the download URL — green like Android's clickable step.
                textColor = if (index == 0) SnapbugAccent else UIColor.blackColor
                numberOfLines = 3
            }
            card.addSubview(bullet)
            card.addSubview(label)
            stepLabels += bullet to label
        }

        digitLabels.clear()
        repeat(CODE_LENGTH) {
            val cell = UILabel().apply {
                font = UIFont.systemFontOfSize(26.0)
                textAlignment = NSTextAlignmentCenter
                textColor = UIColor.blackColor
                layer.cornerRadius = 12.0
                layer.borderWidth = 1.5
                layer.borderColor = UIColor.lightGrayColor.CGColor
            }
            card.addSubview(cell)
            digitLabels += cell
        }

        hiddenField = UITextField().apply {
            keyboardType = UIKeyboardTypeNumberPad
            textColor = UIColor.clearColor
            tintColor = UIColor.clearColor
            backgroundColor = UIColor.clearColor
            delegate = this@RoomCodeViewController
            addTarget(
                target = this@RoomCodeViewController,
                action = NSSelectorFromString("codeChanged:"),
                forControlEvents = UIControlEventEditingChanged,
            )
        }
        card.addSubview(hiddenField)

        val scanButton = UIButton.buttonWithType(UIButtonTypeSystem) as UIButton
        scanButton.apply {
            setTitle("📷  ${Strings.menuScanQr}", forState = UIControlStateNormal)
            setTitleColor(SnapbugAccent, forState = UIControlStateNormal)
            titleLabel?.font = UIFont.systemFontOfSize(17.0)
            addTarget(
                target = this@RoomCodeViewController,
                action = NSSelectorFromString("scanTapped"),
                forControlEvents = UIControlEventTouchUpInside,
            )
        }
        card.addSubview(scanButton)
        this.scanButton = scanButton

        val cancelButton = UIButton.buttonWithType(UIButtonTypeSystem) as UIButton
        cancelButton.apply {
            setTitle(Strings.cancel, forState = UIControlStateNormal)
            setTitleColor(SnapbugAccent, forState = UIControlStateNormal)
            titleLabel?.font = UIFont.boldSystemFontOfSize(17.0)
            addTarget(
                target = this@RoomCodeViewController,
                action = NSSelectorFromString("cancelTapped"),
                forControlEvents = UIControlEventTouchUpInside,
            )
        }
        card.addSubview(cancelButton)
        this.cancelButton = cancelButton

        connectButton = UIButton.buttonWithType(UIButtonTypeSystem) as UIButton
        connectButton.apply {
            setTitle(Strings.roomCodeConnect, forState = UIControlStateNormal)
            setTitleColor(SnapbugAccent, forState = UIControlStateNormal)
            setTitleColor(UIColor.lightGrayColor, forState = UIControlStateDisabled)
            titleLabel?.font = UIFont.boldSystemFontOfSize(17.0)
            setEnabled(false)
            addTarget(
                target = this@RoomCodeViewController,
                action = NSSelectorFromString("connectTapped"),
                forControlEvents = UIControlEventTouchUpInside,
            )
        }
        card.addSubview(connectButton)

        renderCode()
    }

    private var titleLabel: UILabel? = null
    private var introLabel: UILabel? = null
    private var scanButton: UIButton? = null
    private var cancelButton: UIButton? = null
    private val stepLabels = mutableListOf<Pair<UILabel, UILabel>>()
    private var statusLabel: UILabel? = null
    private var forgetButton: UIButton? = null
    private var manualHintLabel: UILabel? = null

    override fun viewWillAppear(animated: Boolean) {
        super.viewWillAppear(animated)
        keyboard.start()
    }

    override fun viewWillDisappear(animated: Boolean) {
        super.viewWillDisappear(animated)
        keyboard.stop()
    }

    override fun viewDidAppear(animated: Boolean) {
        super.viewDidAppear(animated)
        // Not over the lobby status: the keyboard would hide it, and typing is the fallback.
        if (lobbyStatus == null) hiddenField.becomeFirstResponder()
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        val screenW = view.bounds.useContents { size.width }
        val screenH = view.bounds.useContents { size.height }
        val cardW = minOf(screenW - 48.0, 360.0)
        val pad = 24.0
        val contentW = cardW - pad * 2

        var y = pad
        titleLabel?.setFrame(CGRectMake(pad, y, contentW, 72.0))
        y += 80.0
        introLabel?.setFrame(CGRectMake(pad, y, contentW, if (lobbyStatus != null) 44.0 else 22.0))
        y += if (lobbyStatus != null) 52.0 else 30.0
        statusLabel?.let { it.setFrame(CGRectMake(pad, y, contentW, 60.0)); y += 66.0 }
        forgetButton?.let { it.setFrame(CGRectMake(pad, y, contentW, 32.0)); y += 40.0 }
        manualHintLabel?.let { it.setFrame(CGRectMake(pad, y, contentW, 20.0)); y += 28.0 }

        stepLabels.forEach { (bullet, label) ->
            bullet.setFrame(CGRectMake(pad, y, 26.0, 26.0))
            val height = if (label.text?.length ?: 0 > 40) 48.0 else 26.0
            label.setFrame(CGRectMake(pad + 36.0, y, contentW - 36.0, height))
            y += height + 10.0
        }

        y += 6.0
        val gap = 8.0
        val cellW = (contentW - gap * (CODE_LENGTH - 1)) / CODE_LENGTH
        digitLabels.forEachIndexed { index, cell ->
            cell.setFrame(CGRectMake(pad + index * (cellW + gap), y, cellW, 56.0))
        }
        hiddenField.setFrame(CGRectMake(pad, y, contentW, 56.0))
        y += 68.0

        scanButton?.setFrame(CGRectMake(pad, y, contentW, 32.0))
        y += 52.0

        cancelButton?.setFrame(CGRectMake(pad, y, contentW / 2 - 8.0, 40.0))
        connectButton.setFrame(CGRectMake(pad + contentW / 2 + 8.0, y, contentW / 2 - 8.0, 40.0))
        y += 56.0

        // Centre the card in the space above the keyboard; when it does not fit, pin its bottom
        // (code cells, scan QR, Connect) to the keyboard and let the setup steps ride up instead.
        val topInset = view.safeAreaInsets.useContents { top }
        val available = screenH - keyboard.inset
        val centred = maxOf(topInset + 8.0, (available - y) / 2)
        val top = if (keyboard.inset > 0.0) minOf(centred, available - y - 12.0) else maxOf(40.0, (screenH - y) / 2)
        card.setFrame(CGRectMake((screenW - cardW) / 2, top, cardW, y))
    }

    private fun renderCode() {
        digitLabels.forEachIndexed { index, cell ->
            cell.text = code.getOrNull(index)?.toString() ?: ""
            val isCursor = index == code.length
            cell.layer.borderColor = if (isCursor) SnapbugAccent.CGColor else UIColor.lightGrayColor.CGColor
            cell.layer.borderWidth = if (isCursor) 2.0 else 1.5
        }
        connectButton.setEnabled(code.length == CODE_LENGTH)
    }

    @ObjCAction
    fun codeChanged(sender: UITextField) {
        code = (sender.text ?: "").filter { it.isDigit() }.take(CODE_LENGTH)
        // Keep the field's own text in sync so backspace past the cap still works.
        if (sender.text != code) sender.text = code
        renderCode()
        // The sixth digit is the whole code — connect on it instead of asking for one
        // more tap on a button that can do nothing else.
        if (code.length == CODE_LENGTH) connectTapped()
    }

    @ObjCAction
    fun scanTapped() {
        hiddenField.resignFirstResponder()
        onScanQr()
    }

    @ObjCAction
    fun forgetTapped() {
        hiddenField.resignFirstResponder()
        onForgetManual?.invoke()
    }

    @ObjCAction
    fun cancelTapped() {
        hiddenField.resignFirstResponder()
        onCancel()
    }

    @ObjCAction
    fun connectTapped() {
        if (code.length != CODE_LENGTH) return
        hiddenField.resignFirstResponder()
        onConnect(code)
    }

    @ObjCAction
    fun backdropTapped(gesture: UITapGestureRecognizer) {
        val point = gesture.locationInView(view)
        val insideCard = card.frame.useContents {
            val x = point.useContents { x }
            val y = point.useContents { y }
            x >= origin.x && x <= origin.x + size.width && y >= origin.y && y <= origin.y + size.height
        }
        if (!insideCard) cancelTapped()
    }

}

private const val CODE_LENGTH = 6

