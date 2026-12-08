package io.snapbug.sdk.debugfeedback.recorder

import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification

/**
 * События жизненного цикла iOS в таймлайн. На Android их даёт
 * `Application.ActivityLifecycleCallbacks`; на iOS Activity нет, поэтому
 * поле `activity` заполняется именем процесса-приложения.
 *
 * Токен наблюдателя хранится как `Any?`, а не как конкретный протокольный
 * тип: и `addObserverForName`, и `removeObserver` в этом дереве исходников
 * (`OverlayWindow.kt`, `AppLifecycle.ios.kt`) уже используют ровно этот тип
 * для того же самого API — он безопасен независимо от точного типа,
 * который cinterop генерирует для `id<NSObjectProtocol>`, потому что
 * `removeObserver` принимает `Any`.
 */
internal object IosLifecycleTimeline {

    private const val APP_NODE = "UIApplication"

    private var foregroundObserver: Any? = null
    private var backgroundObserver: Any? = null

    /**
     * Идемпотентен: гвардия проверяет ОБА поля, а не только одно, — если бы
     * оба наблюдателя выставлялись двумя раздельными присваиваниями и что-то
     * (маловероятно, но не невозможно) не задало бы одно из них, проверка
     * только по [foregroundObserver] пропустила бы повторный [start] и
     * задвоила бы [backgroundObserver]. Проверка по обоим полям исключает
     * дублирование наблюдателя в любом случае.
     */
    fun start() {
        if (foregroundObserver != null || backgroundObserver != null) return
        val center = NSNotificationCenter.defaultCenter
        foregroundObserver = center.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ -> recordForeground() }
        backgroundObserver = center.addObserverForName(
            name = UIApplicationDidEnterBackgroundNotification,
            `object` = null,
            queue = NSOperationQueue.mainQueue,
        ) { _ -> recordBackground() }
    }

    fun stop() {
        val center = NSNotificationCenter.defaultCenter
        foregroundObserver?.let { center.removeObserver(it) }
        backgroundObserver?.let { center.removeObserver(it) }
        foregroundObserver = null
        backgroundObserver = null
    }

    fun recordForeground() = record(LifecycleEventNames.FOREGROUND)

    fun recordBackground() = record(LifecycleEventNames.BACKGROUND)

    private fun record(event: String) {
        TimelineStore.record { ts, screen ->
            TimelineEvent.Lifecycle(tsMs = ts, screen = screen, event = event, activity = APP_NODE)
        }
    }
}
