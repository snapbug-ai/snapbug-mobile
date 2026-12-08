@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.issues

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.debugfeedback.internal.SnapbugAccent
import io.snapbug.sdk.debugfeedback.internal.SnapbugError
import io.snapbug.sdk.debugfeedback.internal.SnapbugStatusConnected
import io.snapbug.sdk.debugfeedback.internal.SnapbugStatusDisconnected
import io.snapbug.sdk.debugfeedback.internal.SnapbugStatusLocal
import io.snapbug.sdk.debugfeedback.internal.SnapbugStatusLocalContainer
import io.snapbug.sdk.debugfeedback.internal.SnapbugStatusSent
import io.snapbug.sdk.debugfeedback.internal.SnapbugStatusSentContainer
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.reportcore.ReportListing
import io.snapbug.sdk.debugfeedback.reports.ReportsEngine
import io.snapbug.sdk.debugfeedback.reports.ReportsRuntime
import io.snapbug.sdk.debugfeedback.reports.SHARE_DIR_NAME
import io.snapbug.reportcore.StoredReport
import io.snapbug.sdk.debugfeedback.reports.connectedFlowOf
import io.snapbug.sdk.debugfeedback.reports.writeForShare
import io.snapbug.sdk.debugfeedback.video.toNSData
import io.snapbug.sdk.SnapbugLogger
import kotlinx.cinterop.CValue
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.snapbug.sdk.utils.IO
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import platform.CoreGraphics.CGRect
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSSelectorFromString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.UIKit.*

/**
 * iOS-список отчётов, двойник Android `IssuesScreen`: пакеты `.snapbug` из [ReportsRuntime].
 * Экран ничего не отправляет сам: «Отправить» запускает проход очереди ([ReportsEngine.resend]),
 * статусы пишет очередь, список обновляется из [ReportsEngine.listing]. SDK не запущен —
 * список пуст. Строки рисуются вручную в scroll view — как и остальной iOS-оверлей: источник
 * данных UITableView потребовал бы реализации ObjC-протокола без выигрыша на таких размерах.
 *
 * Всё, что трогает UIKit, идёт на главном потоке ([scope] — `Dispatchers.Main`); чтение и
 * удаление в хранилище — на `Dispatchers.IO`.
 */
internal class IssuesViewController(
    private val onBack: () -> Unit,
) : UIViewController(nibName = null, bundle = null) {

    private val scope = CoroutineScope(Dispatchers.Main)

    /** Запущенный движок отчётов; `null` — SDK ещё не запущен (появится позже — экран увидит). */
    private var engine: ReportsEngine? = null
    private var listing: ReportListing? = null
    private val reports: List<StoredReport> get() = listing?.reports.orEmpty()
    private var isConnected: Boolean = false
    /** Этап Flow доставленных отчётов: список задач демона + живые runUpdate поверх. */
    private var flowStatuses: Map<String, String?> = emptyMap()
    private val liveStatuses = mutableMapOf<String, String>()
    private var openRun: RunViewController? = null
    /**
     * Копия для «Поделиться» в работе (пакет до 1 ГиБ копируется секунды). Новый share в это
     * время игнорируется: иначе он вычистил бы каталог копий из-под первого, и тот отдал бы
     * наружу удалённый файл. Только главный поток.
     */
    private var shareInProgress = false

    /**
     * Декодированные миниатюры по id отчёта: пакет неизменяем, поэтому миниатюра декодируется
     * один раз, а не на каждую перерисовку списка. `null` — миниатюры нет или она не читается.
     */
    private val thumbnails = mutableMapOf<String, UIImage?>()

    private lateinit var scrollView: UIScrollView
    private lateinit var emptyTitle: UILabel
    private lateinit var emptyHint: UILabel
    private lateinit var statusDot: UIView
    private var backButton: UIButton? = null
    private var titleLabel: UILabel? = null

    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor.systemBackgroundColor

        val back = UIButton.buttonWithType(UIButtonTypeSystem) as UIButton
        back.setTitle("←", forState = UIControlStateNormal)
        back.titleLabel?.font = UIFont.systemFontOfSize(28.0)
        back.addTarget(
            target = this,
            action = NSSelectorFromString("backTapped"),
            forControlEvents = UIControlEventTouchUpInside,
        )
        view.addSubview(back)
        backButton = back

        val title = UILabel().apply {
            text = Strings.issuesTitle
            font = UIFont.boldSystemFontOfSize(24.0)
        }
        view.addSubview(title)
        titleLabel = title

        statusDot = UIView().apply {
            layer.cornerRadius = 5.0
            backgroundColor = SnapbugStatusDisconnected
        }
        view.addSubview(statusDot)

        emptyTitle = UILabel().apply {
            text = Strings.issuesEmpty
            font = UIFont.systemFontOfSize(17.0)
            textAlignment = NSTextAlignmentCenter
            textColor = UIColor.labelColor
        }
        view.addSubview(emptyTitle)

        emptyHint = UILabel().apply {
            text = Strings.issuesEmptyHint
            font = UIFont.systemFontOfSize(14.0)
            textAlignment = NSTextAlignmentCenter
            textColor = UIColor.secondaryLabelColor
            numberOfLines = 3
        }
        view.addSubview(emptyHint)

        scrollView = UIScrollView()
        view.addSubview(scrollView)

        observe()
        observeFlow()
    }

    /**
     * Подписки экрана. Движок берётся из [ReportsRuntime.engineState], а не один раз: рантайм
     * может запуститься, пока экран открыт. Список перечитывается сам после каждого изменения;
     * [ReportsEngine.refresh] здесь — на случай, если хранилище поменялось без движка, пока
     * экран был закрыт. Подключение — живое, от него зависят точка статуса и кнопка отправки.
     */
    private fun observe() {
        scope.launch {
            ReportsRuntime.engineState.collectLatest { current ->
                engine = current
                if (current == null) {
                    listing = null
                    renderRows()
                    return@collectLatest
                }
                launch(Dispatchers.IO) { current.refresh() }
                current.listing.collect { value ->
                    listing = value
                    renderRows()
                }
            }
        }
        scope.launch {
            connectedFlowOf(current = { Snapbug.instance }, stateOf = { it.connectionState }).collect { connected ->
                isConnected = connected
                // Список задач — этапы Flow; заодно подписывает устройство на живые runUpdate.
                if (connected) plugin()?.requestTasks()
                statusDot.backgroundColor = if (connected) SnapbugStatusConnected else SnapbugStatusDisconnected
                renderRows()
            }
        }
    }

    private fun plugin(): SnapbugDebugFeedbackPlugin? =
        runCatching { Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class) }.getOrNull()

    private fun observeFlow() {
        val p = plugin() ?: return
        scope.launch {
            p.tasks.collect { tasks ->
                flowStatuses = tasks.orEmpty().associate { it.id to it.flowStatus }
                renderRows()
            }
        }
        scope.launch {
            p.flowEvents.collect { event ->
                if (event.method != Protocol.ToDevice.DebugFeedback.Method.RunUpdate) return@collect
                val body = runCatching { Json.parseToJsonElement(event.body).jsonObject }.getOrNull() ?: return@collect
                val taskId = body["taskId"]?.jsonPrimitive?.contentOrNull ?: return@collect
                body["flowStatus"]?.jsonPrimitive?.contentOrNull?.let { liveStatuses[taskId] = it }
                renderRows()
            }
        }
    }

    override fun viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        val width = view.bounds.useContents { size.width }
        val height = view.bounds.useContents { size.height }
        val top = view.safeAreaInsets.useContents { top }

        backButton?.setFrame(CGRectMake(12.0, top + 8.0, 44.0, 44.0))
        titleLabel?.setFrame(CGRectMake(60.0, top + 8.0, width - 110.0, 44.0))
        statusDot.setFrame(CGRectMake(width - 32.0, top + 25.0, 10.0, 10.0))

        val listTop = top + 60.0
        scrollView.setFrame(CGRectMake(0.0, listTop, width, height - listTop))
        emptyTitle.setFrame(CGRectMake(32.0, height / 2 - 40.0, width - 64.0, 24.0))
        emptyHint.setFrame(CGRectMake(32.0, height / 2 - 12.0, width - 64.0, 60.0))
        renderRows()
    }

    private fun renderRows() {
        (scrollView.subviews as List<*>).forEach { (it as? UIView)?.removeFromSuperview() }

        val current = reports
        val alive = current.mapTo(HashSet()) { it.reportId }
        thumbnails.keys.retainAll(alive)

        val empty = current.isEmpty() || engine == null
        emptyTitle.setHidden(!empty)
        emptyHint.setHidden(!empty)

        val width = scrollView.bounds.useContents { size.width }
        if (width <= 0.0) return
        var y = 8.0
        if (listing?.lowSpaceWithPending == true) {
            scrollView.addSubview(buildLowSpaceBanner(y, width - 24.0))
            y += BANNER_HEIGHT + 8.0
        }
        if (!empty) {
            current.forEachIndexed { index, report ->
                scrollView.addSubview(buildRow(report, index, y, width - 24.0))
                y += ROW_HEIGHT + 8.0
            }
        }
        scrollView.setContentSize(CGSizeMake(width, y))
    }

    /** «Мало места, есть неотправленные»: новые отчёты могут вытеснить старые неотправленные. */
    private fun buildLowSpaceBanner(y: Double, bannerWidth: Double): UIView =
        UILabel(frame = CGRectMake(12.0, y, bannerWidth, BANNER_HEIGHT)).apply {
            text = "ⓘ ${Strings.issuesLowSpaceWithPending}"
            font = UIFont.systemFontOfSize(12.0)
            textColor = SnapbugStatusLocal
            backgroundColor = SnapbugStatusLocalContainer
            numberOfLines = 2
            layer.cornerRadius = 10.0
            clipsToBounds = true
        }

    private fun buildRow(report: StoredReport, index: Int, y: Double, rowWidth: Double): UIView {
        val textWidth = rowWidth - 76.0 - 136.0
        val row = UIView(frame = CGRectMake(12.0, y, rowWidth, ROW_HEIGHT)).apply {
            backgroundColor = UIColor.secondarySystemBackgroundColor
            layer.cornerRadius = 14.0
        }

        val isVideo = isVideoReport(report)
        val thumbImage = thumbnailFor(report)
        val thumb = UIImageView(frame = CGRectMake(8.0, 8.0, 56.0, 56.0)).apply {
            contentMode = UIViewContentMode.UIViewContentModeScaleAspectFill
            clipsToBounds = true
            layer.cornerRadius = 6.0
            backgroundColor = UIColor.tertiarySystemFillColor
            image = thumbImage
        }
        row.addSubview(thumb)
        if (thumbImage == null) {
            // Без миниатюры (нет согласия на скриншоты, пакет не читается) — заглушка по типу.
            val placeholder = UILabel(frame = CGRectMake(8.0, 8.0, 56.0, 56.0)).apply {
                text = if (isVideo) "🎬" else "📷"
                font = UIFont.systemFontOfSize(20.0)
                textAlignment = NSTextAlignmentCenter
            }
            row.addSubview(placeholder)
        }

        val typeLabel = if (isVideo) Strings.issueTypeVideo else Strings.issueTypeScreenshot
        val manifest = report.manifest
        val title = UILabel(frame = CGRectMake(76.0, 10.0, textWidth, 20.0)).apply {
            text = if (manifest == null) Strings.issuesUnreadable else manifest.description.ifBlank { typeLabel }
            font = UIFont.systemFontOfSize(15.0)
            textColor = UIColor.labelColor
            lineBreakMode = NSLineBreakByTruncatingTail
        }
        row.addSubview(title)

        // Тап по доставленному отчёту — его прогон: вопросы, гейты, менеджер.
        if (showsFlowStage(report)) {
            val open = UIButton.buttonWithType(UIButtonTypeCustom) as UIButton
            open.setFrame(CGRectMake(0.0, 0.0, 76.0 + textWidth, ROW_HEIGHT))
            open.setTag(index.toLong())
            open.addTarget(this, NSSelectorFromString("openTapped:"), UIControlEventTouchUpInside)
            row.addSubview(open)
        }

        val subtitle = UILabel(frame = CGRectMake(76.0, 30.0, textWidth, 16.0)).apply {
            text = "$typeLabel · ${formatTime(report.state.createdAtMs)}"
            font = UIFont.systemFontOfSize(12.0)
            textColor = UIColor.secondaryLabelColor
            lineBreakMode = NSLineBreakByTruncatingTail
        }
        row.addSubview(subtitle)

        val badge = reportBadge(report)
        // Доставленный отчёт показывает этап Flow, недоставленный — доставку (как на Android).
        val stage = if (showsFlowStage(report)) flowStage(liveStatuses[report.reportId] ?: flowStatuses[report.reportId]) else null
        val colors = if (stage != null) flowStageColors(stage) else badgeColors(badge.kind)
        val badgeLabel = UILabel().apply {
            text = when {
                stage != null -> flowStageLabel(stage)
                badge.kind == ReportBadgeKind.SENT -> "✓ ${badge.label}"
                else -> badge.label
            }
            font = UIFont.systemFontOfSize(11.0)
            textAlignment = NSTextAlignmentCenter
            textColor = colors.content
            backgroundColor = colors.container
            layer.cornerRadius = 9.0
            clipsToBounds = true
        }
        val badgeWidth = minOf(textWidth, badgeLabel.intrinsicContentSize.useContents { width } + 14.0)
        badgeLabel.setFrame(CGRectMake(76.0, 49.0, badgeWidth, 18.0))
        row.addSubview(badgeLabel)

        // Локализованная причина неудачной отправки — рядом с бейджем, без сырого текста ошибки.
        badge.detail?.let { detail ->
            val detailX = 76.0 + badgeWidth + 6.0
            val detailLabel = UILabel(frame = CGRectMake(detailX, 49.0, maxOf(0.0, 76.0 + textWidth - detailX), 18.0)).apply {
                text = detail
                font = UIFont.systemFontOfSize(11.0)
                textColor = SnapbugError
                lineBreakMode = NSLineBreakByTruncatingTail
            }
            row.addSubview(detailLabel)
        }

        // Отправка — только отчёту, который очередь действительно отправит: pending и читаемому.
        if (!report.isDamaged) {
            val canSend = isConnected && canResend(report)
            val send = UIButton.buttonWithType(UIButtonTypeSystem) as UIButton
            send.setTitle("➤", forState = UIControlStateNormal)
            send.titleLabel?.font = UIFont.systemFontOfSize(20.0)
            send.setTitleColor(
                if (canSend) SnapbugStatusConnected else UIColor.tertiaryLabelColor,
                forState = UIControlStateNormal,
            )
            send.setFrame(CGRectMake(rowWidth - 84.0, 20.0, 32.0, 32.0))
            send.enabled = canSend
            send.tag = index.toLong()
            send.addTarget(
                target = this,
                action = NSSelectorFromString("sendTapped:"),
                forControlEvents = UIControlEventTouchUpInside,
            )
            row.addSubview(send)
        }

        // «Поделиться»: меню из доступных действий — файл отчёта целиком и/или скриншот.
        if (shareActions(report).isNotEmpty()) {
            val share = UIButton.buttonWithType(UIButtonTypeSystem) as UIButton
            share.setImage(UIImage.systemImageNamed("square.and.arrow.up"), forState = UIControlStateNormal)
            share.tintColor = UIColor.secondaryLabelColor
            share.setFrame(CGRectMake(rowWidth - 124.0, 20.0, 32.0, 32.0))
            share.tag = index.toLong()
            share.addTarget(
                target = this,
                action = NSSelectorFromString("shareTapped:"),
                forControlEvents = UIControlEventTouchUpInside,
            )
            row.addSubview(share)
        }

        // Отчёт в отправке удалять нельзя: пакет сейчас читает очередь.
        val deletable = canDelete(report)
        val delete = UIButton.buttonWithType(UIButtonTypeSystem) as UIButton
        delete.setTitle("✕", forState = UIControlStateNormal)
        delete.titleLabel?.font = UIFont.systemFontOfSize(18.0)
        delete.setTitleColor(
            if (deletable) UIColor.secondaryLabelColor else UIColor.tertiaryLabelColor,
            forState = UIControlStateNormal,
        )
        delete.setFrame(CGRectMake(rowWidth - 44.0, 20.0, 32.0, 32.0))
        delete.enabled = deletable
        delete.tag = index.toLong()
        delete.addTarget(
            target = this,
            action = NSSelectorFromString("deleteTapped:"),
            forControlEvents = UIControlEventTouchUpInside,
        )
        row.addSubview(delete)

        return row
    }

    /** Миниатюра из пакета (`StoredReport.thumbnail`), декодированная один раз на отчёт. */
    private fun thumbnailFor(report: StoredReport): UIImage? {
        if (thumbnails.containsKey(report.reportId)) return thumbnails[report.reportId]
        val image = report.thumbnail?.takeIf { it.isNotEmpty() }?.let { UIImage(data = it.toNSData()) }
        thumbnails[report.reportId] = image
        return image
    }

    @ObjCAction
    fun backTapped() {
        dispose()
        onBack()
    }

    @ObjCAction
    fun openTapped(sender: UIButton) {
        val report = reports.getOrNull(sender.tag.toInt()) ?: return
        val title = report.manifest?.description?.ifBlank { null } ?: Strings.taskDetailTitle
        val vc = RunViewController(report.reportId, title, onBack = { dismissRun() })
        vc.modalPresentationStyle = UIModalPresentationFullScreen
        openRun = vc
        presentViewController(vc, animated = true, completion = null)
    }

    private fun dismissRun() {
        openRun?.dismissViewControllerAnimated(true, completion = null)
        openRun = null
    }

    /** Отменяет подписки экрана и незавершённое удаление, иначе они удерживали бы закрытый экран. */
    fun dispose() {
        openRun?.dispose()
        scope.cancel()
    }

    /** Отчёт уже `pending`: пересборки нет, только проход очереди (при подключении). */
    @ObjCAction
    fun sendTapped(sender: UIButton) {
        val current = engine ?: return
        val report = reports.getOrNull(sender.tag.toInt()) ?: return
        sender.enabled = false
        // Связь пропала между кадром и нажатием: статус не изменится, и без перерисовки кнопка осталась бы серой.
        if (!current.resend(report.reportId)) renderRows()
    }

    /**
     * Меню «Поделиться» (action sheet) из действий [shareActions]. Якорь для iPad-поповеров
     * запоминается в координатах [view] в момент нажатия: строки перерисовываются при каждом
     * изменении списка, и сама кнопка к моменту показа может быть уже снята с экрана.
     */
    @ObjCAction
    fun shareTapped(sender: UIButton) {
        val current = engine ?: return
        val report = reports.getOrNull(sender.tag.toInt()) ?: return
        val actions = shareActions(report)
        if (actions.isEmpty()) return
        val anchor = sender.convertRect(sender.bounds, toView = view)
        val sheet = UIAlertController.alertControllerWithTitle(
            null, message = null, preferredStyle = UIAlertControllerStyleActionSheet,
        )
        actions.forEach { action ->
            val title = when (action) {
                ReportShareAction.PACKAGE -> Strings.issuesShareReport
                ReportShareAction.SCREENSHOT -> Strings.issuesShareScreenshot
            }
            sheet.addAction(
                UIAlertAction.actionWithTitle(title, style = UIAlertActionStyleDefault) { _ ->
                    when (action) {
                        ReportShareAction.PACKAGE -> confirmSharePackage(current, report, anchor)
                        ReportShareAction.SCREENSHOT -> shareScreenshot(current, report, anchor)
                    }
                },
            )
        }
        sheet.addAction(UIAlertAction.actionWithTitle(Strings.cancel, style = UIAlertActionStyleCancel, handler = null))
        anchorPopover(sheet, anchor)
        presentViewController(sheet, animated = true, completion = null)
    }

    /**
     * Подтверждение перед отдачей пакета наружу: в нём исходные скриншоты и данные, согласие на
     * которые давалось для десктопа ([packageShareWarning]).
     */
    private fun confirmSharePackage(current: ReportsEngine, report: StoredReport, anchor: CValue<CGRect>) {
        val alert = UIAlertController.alertControllerWithTitle(
            Strings.issuesShareReportConfirmTitle,
            message = packageShareWarning(report),
            preferredStyle = UIAlertControllerStyleAlert,
        )
        alert.addAction(UIAlertAction.actionWithTitle(Strings.cancel, style = UIAlertActionStyleCancel, handler = null))
        alert.addAction(
            UIAlertAction.actionWithTitle(Strings.issuesShare, style = UIAlertActionStyleDefault) { _ ->
                sharePackage(current, report.reportId, anchor)
            },
        )
        presentViewController(alert, animated = true, completion = null)
    }

    /**
     * Копия пакета в `NSTemporaryDirectory()/snapbug_share/` (потоково, на IO-диспетчере движка)
     * и системное окно с файлом `sb_*.zip` ([sharedPackageFileName]). Сам пакет наружу не отдаётся: очередь может
     * удалить его после доставки.
     */
    private fun sharePackage(current: ReportsEngine, reportId: String, anchor: CValue<CGRect>) {
        launchShare {
            val copy = current.copyPackageForShare(reportId, shareDir(), sharedPackageFileName(reportId))
            if (copy == null) presentShareFailed() else presentShareSheet(copy.toString(), anchor)
        }
    }

    /** Картинка без раскрытия размытого ([shareableScreenshotPath]) — файлом JPEG. */
    private fun shareScreenshot(current: ReportsEngine, report: StoredReport, anchor: CValue<CGRect>) {
        val entryPath = shareableScreenshotPath(report) ?: return
        launchShare {
            val bytes = current.readEntry(report.reportId, entryPath)
            val file = bytes?.let {
                withContext(Dispatchers.IO) {
                    try {
                        writeForShare(SystemFileSystem, it, shareDir(), sharedScreenshotFileName(report.reportId))
                    } catch (e: Exception) {
                        SnapbugLogger.logError("IssuesViewController: screenshot for share failed", e)
                        null
                    }
                }
            }
            if (file == null) presentShareFailed() else presentShareSheet(file.toString(), anchor)
        }
    }

    private fun launchShare(block: suspend () -> Unit) {
        if (shareInProgress) return
        shareInProgress = true
        scope.launch {
            try {
                block()
            } finally {
                shareInProgress = false
            }
        }
    }

    private fun presentShareSheet(filePath: String, anchor: CValue<CGRect>) {
        val activity = UIActivityViewController(
            activityItems = listOf(NSURL.fileURLWithPath(filePath)),
            applicationActivities = null,
        )
        anchorPopover(activity, anchor)
        presentViewController(activity, animated = true, completion = null)
    }

    private fun presentShareFailed() {
        val alert = UIAlertController.alertControllerWithTitle(
            null, message = Strings.issuesShareFailed, preferredStyle = UIAlertControllerStyleAlert,
        )
        alert.addAction(UIAlertAction.actionWithTitle("OK", style = UIAlertActionStyleDefault, handler = null))
        presentViewController(alert, animated = true, completion = null)
    }

    /**
     * На iPad action sheet и окно «Поделиться» показываются поповером, и без источника UIKit
     * бросает исключение. Источник — [view] с прямоугольником нажатой кнопки.
     */
    private fun anchorPopover(controller: UIViewController, anchor: CValue<CGRect>) {
        controller.popoverPresentationController?.let { popover ->
            popover.sourceView = view
            popover.sourceRect = anchor
        }
    }

    /**
     * `false` от [ReportsEngine.delete] — отчёт ушёл в отправку между кадром и нажатием:
     * список сам покажет «отправляется», удалять нечего.
     */
    @ObjCAction
    fun deleteTapped(sender: UIButton) {
        val current = engine ?: return
        val report = reports.getOrNull(sender.tag.toInt()) ?: return
        sender.enabled = false
        scope.launch {
            val deleted = withContext(Dispatchers.IO) { current.delete(report.reportId) }
            // Удалённый отчёт уберёт перечитанный список; неудалённому вернуть кнопку.
            if (!deleted) renderRows()
        }
    }
}

/** Каталог копий для «Поделиться»: `NSTemporaryDirectory()/snapbug_share`. */
private fun shareDir(): Path = Path(NSTemporaryDirectory(), SHARE_DIR_NAME)

private class BadgeColors(val content: UIColor, val container: UIColor)

/** Цвета этапа Flow — как у Android `flowStageColor`; акцент — там, где ход за человеком. */
private fun flowStageColors(stage: FlowStage): BadgeColors = when (stage) {
    FlowStage.DONE -> BadgeColors(SnapbugStatusSent, SnapbugStatusSentContainer)
    FlowStage.INBOX, FlowStage.IN_PROGRESS -> BadgeColors(SnapbugStatusLocal, SnapbugStatusLocalContainer)
    FlowStage.WAITING -> BadgeColors(SnapbugAccent, SnapbugAccent.colorWithAlphaComponent(0.12))
    FlowStage.STOPPED -> BadgeColors(SnapbugError, SnapbugError.colorWithAlphaComponent(0.08))
    FlowStage.CANCELLED, FlowStage.DISMISSED, FlowStage.SENT ->
        BadgeColors(UIColor.secondaryLabelColor, UIColor.tertiarySystemFillColor)
}

/** Цвета бейджа по виду — те же токены, что у Android `DeliveryBadge`. */
private fun badgeColors(kind: ReportBadgeKind): BadgeColors = when (kind) {
    ReportBadgeKind.SENT -> BadgeColors(SnapbugStatusSent, SnapbugStatusSentContainer)
    ReportBadgeKind.SENDING, ReportBadgeKind.ON_DEVICE -> BadgeColors(SnapbugStatusLocal, SnapbugStatusLocalContainer)
    ReportBadgeKind.NOT_SENT, ReportBadgeKind.CORRUPT -> BadgeColors(SnapbugError, SnapbugError.colorWithAlphaComponent(0.08))
}

/** Formatter setup is expensive and the format is fixed, so build it once. */
private val TIME_FORMATTER = NSDateFormatter().apply { dateFormat = "MMM d, HH:mm" }

private fun formatTime(epochMs: Long): String =
    TIME_FORMATTER.stringFromDate(NSDate.dateWithTimeIntervalSince1970(epochMs / 1000.0))

private const val ROW_HEIGHT = 72.0
private const val BANNER_HEIGHT = 40.0
