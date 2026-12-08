package io.snapbug.sdk.debugfeedback.shake

import platform.Foundation.NSNotificationCenter
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationState

/**
 * Держит [ShakeController] в курсе того, на переднем плане ли хост. На Android
 * это делают `ActivityLifecycleCallbacks`, здесь — `NSNotificationCenter`.
 *
 * Зачем вообще: акселерометр в фоне слушать нельзя — это чистый расход батареи,
 * а поднять оверлей в фоне всё равно некуда.
 *
 * Токен наблюдателя хранится как `Any?`, а не как конкретный протокольный тип:
 * см. комментарий в `recorder/IosLifecycleTimeline.kt` — `addObserverForName` и
 * `removeObserver` в этом дереве исходников уже используют ровно этот тип для
 * того же самого API.
 */
internal object IosShakeLifecycle {

    private var foregroundObserver: Any? = null
    private var backgroundObserver: Any? = null

    /**
     * Идемпотентен: гвардия проверяет ОБА поля, а не только одно — см. тот же
     * комментарий в `IosLifecycleTimeline.kt`.
     */
    fun start(controller: ShakeController) {
        if (foregroundObserver != null || backgroundObserver != null) return
        val center = NSNotificationCenter.defaultCenter
        foregroundObserver = center.addObserverForName(
            name = UIApplicationDidBecomeActiveNotification,
            `object` = null,
            queue = null,
        ) { _ -> controller.onHostForeground() }
        backgroundObserver = center.addObserverForName(
            name = UIApplicationDidEnterBackgroundNotification,
            `object` = null,
            queue = null,
        ) { _ -> controller.onHostBackground() }
        // start() обычно зовётся из уже активного приложения, и тогда DidBecomeActive
        // для него больше не придёт — сидируем состояние ПО ФАКТУ, а не предполагаем
        // его: SDK можно проинициализировать и до того, как приложение стало активным
        // (например, до первого onboarding-экрана), и тогда акселерометр не должен
        // слушать раньше первого настоящего DidBecomeActive. Так же читает состояние
        // Android SDK ([io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk.init]).
        if (UIApplication.sharedApplication.applicationState == UIApplicationState.UIApplicationStateActive) {
            controller.onHostForeground()
        }
    }

    fun stop() {
        val center = NSNotificationCenter.defaultCenter
        foregroundObserver?.let { center.removeObserver(it) }
        backgroundObserver?.let { center.removeObserver(it) }
        foregroundObserver = null
        backgroundObserver = null
    }
}
