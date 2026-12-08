@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package io.snapbug.sdk.debugfeedback.recorder

import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSSelectorFromString
import platform.UIKit.UIApplication
import platform.UIKit.UIGestureRecognizer
import platform.UIKit.UIGestureRecognizerDelegateProtocol
import platform.UIKit.UIGestureRecognizerStateEnded
import platform.UIKit.UITapGestureRecognizer
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowDidBecomeKeyNotification
import platform.darwin.NSObject

/**
 * Тапы у хостов на UIKit. У Compose-хостов эти же тапы ловит
 * `SnapbugTimelineRoot`; чтобы событие не записалось дважды, при активной
 * обёртке перехват не ставится через общий [shouldRecordPlatformTap] —
 * решение принимает вызывающая сторона.
 *
 * `cancelsTouchesInView = false` обязателен: иначе распознаватель съедает
 * нажатия и приложение перестаёт реагировать на кнопки.
 *
 * **Ключевого окна может не быть в момент [start].** Канонический путь
 * интеграции — `Snapbug.start()` внутри SwiftUI `App.init()` (см.
 * `SnapbugDebugFeedbackSwift/Sources/Snapbug/SnapbugDebugFeedback.swift`) —
 * выполняется ДО того, как `UIWindowScene` подключена, то есть до появления
 * хоть одного ключевого окна. `OverlayWindow.awaitWindowScene()` уже наступала
 * на эти грабли: тихий `return`, когда сцены ещё нет, означал, что пузырь не
 * появлялся вообще никогда за весь процесс. Здесь тот же приём: подписка на
 * `UIWindowDidBecomeKeyNotification`, которая переживает [start] до [stop] —
 * не одноразовая, потому что покрывает и появление ПЕРВОГО ключевого окна, и
 * ЛЮБУЮ последующую его смену (хост подменяет `UIWindow`, `UIAlertController`
 * показывается на своём окне, подключается вторая сцена) — каждая такая смена
 * иначе оставила бы распознаватель висеть на уже неактуальном окне и тапы
 * молча терялись бы до конца процесса.
 *
 * **Окна самого Snapbug исключены.** Оверлей создаёт собственные полноэкранные
 * окна для своего UI (пузырь, меню, аннотация, видео, QR, код комнаты, Ask AI,
 * Issues) и делает часть из них ключевыми (`makeKeyAndVisible()`). Без
 * исключения ключевое окно аннотации перехватило бы распознаватель у окна
 * хоста на всё время аннотирования — сессия набора описания и нажатия Send
 * попала бы в баг-репорт как тапы пользователя, причём в хвост таймлайна,
 * который читают первым. Хуже: ни один из экранов Snapbug не восстанавливает
 * `keyWindow` хосту при закрытии, так что без исключения отвязка от окна
 * хоста была бы необратимой до конца процесса — тот же симптом, что и
 * отсутствие ключевого окна при [start], но достижимый после первого же
 * баг-репорта. [SnapbugOwnedWindows] и [shouldCaptureWindow] закрывают оба
 * случая одним инвариантом: окно из реестра не получает распознаватель И не
 * вызывает отвязку от текущего — [attachToKeyWindow] выходит раньше любых
 * побочных эффектов.
 */
internal object UiKitTapCapture {

    private var recognizer: UITapGestureRecognizer? = null
    private var window: UIWindow? = null
    private var handler: Handler? = null
    private var windowObserver: Any? = null

    /** Идемпотентен: повторный [start] до [stop] не должен задваивать подписку. */
    fun start() {
        if (windowObserver != null) return
        attachToKeyWindow(initialCandidateWindow())
        windowObserver = NSNotificationCenter.defaultCenter.addObserverForName(
            name = UIWindowDidBecomeKeyNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { notification ->
            // Блок мог быть уже поставлен в очередь `mainQueue` ДО того, как stop()
            // снял подписку — removeObserver останавливает будущие доставки, но не
            // то, что уже ждёт своей очереди. Без этой проверки такой блок всё
            // равно переприкрепил бы распознаватель после stop(), оставляя висеть
            // и его, и удержанное им окно хоста.
            if (windowObserver == null) return@addObserverForName
            // `notification.object` — то окно, которое ИМЕННО СЕЙЧАС стало ключевым;
            // устаревший `UIApplication.sharedApplication.keyWindow` на iOS 13+ при
            // нескольких сценах (iPad, split view) возвращает ПЕРВОЕ ключевое окно
            // среди всех сцен, что не обязательно то же самое окно, о котором это
            // уведомление и пришло.
            attachToKeyWindow(notification?.`object` as? UIWindow)
        }
    }

    fun stop() {
        windowObserver?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        windowObserver = null
        detach()
    }

    /**
     * Окно-кандидат для самой первой попытки в [start], ДО того, как придёт
     * хоть одно [UIWindowDidBecomeKeyNotification].
     *
     * Обычно это просто текущее ключевое окно. Но если [start] вызван, пока
     * ключевым оказалось окно самого Snapbug (хост включает `collectTimeline`
     * в рантайме, пока открыт какой-то экран оверлея — обычная
     * последовательность запуска этого не касается: `start()` внутри
     * SwiftUI `App.init()` отрабатывает до подключения хоть одной сцены, то
     * есть до появления вообще какого-либо ключевого окна), брать это окно
     * бессмысленно — [attachToKeyWindow] его всё равно молча отбросит, а
     * поскольку ни один экран Snapbug не возвращает `keyWindow` хосту при
     * закрытии, следующего уведомления, которое могло бы это исправить,
     * никогда не будет. Резервный вариант — первое ВИДИМОЕ окно ТОЙ ЖЕ СЦЕНЫ,
     * которое Snapbug не создавал.
     *
     * Фильтры здесь не косметические. `UIApplication.windows` отдаёт все окна
     * всех подключённых сцен, включая скрытые: скрытое окно не получает касаний
     * вообще, а окно чужой сцены (iPad, split view, внешний дисплей) получает
     * касания другого экрана. В обоих случаях распознаватель молча висел бы там,
     * куда пользователь не тапает, и перехват был бы выключен без единого следа.
     */
    private fun initialCandidateWindow(): UIWindow? {
        // Inside SwiftUI `App.init()` UIApplicationMain has not run yet, so there is no
        // UIApplication at all: `sharedApplication` is nil despite its non-null Kotlin type, and
        // `.windows` on it came back nil and crashed start() with SIGSEGV. No app — no window;
        // the UIWindowDidBecomeKeyNotification observer attaches once the first one appears.
        val application = UIApplication.sharedApplication as UIApplication? ?: return null
        val ownedWindows = SnapbugOwnedWindows.snapshot()
        val keyWindow = application.keyWindow
        if (keyWindow != null && shouldCaptureWindow(keyWindow, ownedWindows)) return keyWindow
        // Сцену берём у ключевого окна, даже если оно принадлежит Snapbug: окна
        // Snapbug живут в той же сцене, что и хост, так что это ровно та сцена, с
        // которой сейчас работает пользователь. Ключевого окна нет — скоупить не по
        // чему, тогда ограничиваемся видимостью.
        val scene = keyWindow?.windowScene
        return (application.windows as List<*>?).orEmpty()
            .filterIsInstance<UIWindow>()
            .firstOrNull { candidate ->
                !candidate.hidden &&
                    (scene == null || candidate.windowScene === scene) &&
                    shouldCaptureWindow(candidate, ownedWindows)
            }
    }

    /**
     * Переставляет распознаватель на [keyWindow], если это окно вообще годится
     * и оно ещё не то, к которому мы уже прикреплены. Безопасно вызывать
     * сколько угодно раз, в том числе когда окна ещё нет — тогда просто ничего
     * не происходит до следующего срабатывания [UIWindowDidBecomeKeyNotification].
     *
     * Окно из [SnapbugOwnedWindows] отбрасывается ДО [detach] — это не только
     * "не прикрепляться туда", но и "не отвязываться от текущего окна хоста",
     * что и закрывает случай, когда экран Snapbug становится ключевым поверх
     * уже работающего перехвата.
     */
    private fun attachToKeyWindow(keyWindow: UIWindow?) {
        if (keyWindow == null) return
        if (!shouldCaptureWindow(keyWindow, SnapbugOwnedWindows.snapshot())) return
        // `===`-идентичность здесь опирается на то, что Kotlin/Native кеширует один
        // и тот же Kotlin-wrapper на объект Objective-C: один и тот же `UIWindow`
        // с разных сторон (уведомление, свойство `keyWindow`, поле `window`)
        // сравнивается корректно именно поэтому, а не по совпадению.
        if (window === keyWindow && recognizer != null) return
        detach()
        val target = Handler()
        val gesture = UITapGestureRecognizer(target = target, action = NSSelectorFromString("handleTap:"))
        gesture.cancelsTouchesInView = false
        gesture.delaysTouchesBegan = false
        gesture.delaysTouchesEnded = false
        gesture.delegate = target
        keyWindow.addGestureRecognizer(gesture)
        recognizer = gesture
        window = keyWindow
        handler = target
    }

    private fun detach() {
        recognizer?.let { window?.removeGestureRecognizer(it) }
        recognizer = null
        window = null
        handler = null
    }

    private class Handler : NSObject(), UIGestureRecognizerDelegateProtocol {

        // Распознаватель обязан пропускать нажатия дальше, иначе он
        // конкурирует с кнопками приложения.
        override fun gestureRecognizer(
            gestureRecognizer: UIGestureRecognizer,
            shouldRecognizeSimultaneouslyWithGestureRecognizer: UIGestureRecognizer,
        ): Boolean = true

        @Suppress("unused", "UNUSED_PARAMETER")
        @ObjCAction
        fun handleTap(sender: UITapGestureRecognizer) {
            if (sender.state != UIGestureRecognizerStateEnded) return
            if (!TimelineStore.isActive()) return
            // У Compose-хоста тот же тап уже записала обёртка SnapbugTimelineRoot —
            // решение теперь общее с Android, см. shouldRecordPlatformTap.
            if (!shouldRecordPlatformTap(TapTargetRegistry.isComposeRootActive())) return
            val view = sender.view ?: return
            // Каждое поле читаем внутри useContents: блок кладёт структуру в
            // memScoped-арену, которая освобождается на выходе.
            val point = sender.locationInView(view)
            val x = point.useContents { this.x }
            val y = point.useContents { this.y }
            val hit = view.hitTest(point, withEvent = null)
            val label = try {
                UiKitTapLabelResolver.resolve(hit)
            } catch (_: Throwable) {
                null
            }
            TimelineStore.record { ts, screen ->
                TimelineEvent.Tap(
                    tsMs = ts,
                    screen = screen,
                    x = x.toInt(),
                    y = y.toInt(),
                    target = label,
                )
            }
        }
    }
}
