package io.snapbug.sdk.debugfeedback.shake

import io.snapbug.reportcore.ShakeAlgorithm
import io.snapbug.reportcore.deviceShakeThresholdScale
import io.snapbug.sdk.debugfeedback.DebugFeedbackConfig

/**
 * Решает, когда детектор встряхивания должен работать, и держит его состояние.
 *
 * Монитор поднимается, только когда выполнены ВСЕ условия:
 * - SDK включён (`DebugFeedbackConfig.enabled`);
 * - хост разрешил шейк (`DebugFeedbackConfig.shakeToOpen`) — это потолок возможностей;
 * - пользователь не выключил тоггл ([ShakePreference]);
 * - хост на переднем плане — в фоне акселерометр не слушаем, это только батарея.
 *
 * Живёт на процессном уровне SDK, а НЕ внутри оверлея: оверлей при «Close»
 * уничтожается вместе со своим сервисом (Android) или окном (iOS), и слушать
 * оттуда было бы нечему.
 *
 * Класс не потокобезопасен и рассчитан на вызовы с main-потока: его дёргают
 * lifecycle-колбэки Activity (Android) и наблюдатели NSNotificationCenter (iOS).
 */
internal class ShakeController(
    private val preference: ShakePreference = createShakePreference(),
    private val monitorFactory: (ShakeAlgorithm, () -> Unit) -> ShakeMonitorHandle =
        { algorithm, onShake -> ShakeMonitor(algorithm, onShake) },
) {
    private var config: DebugFeedbackConfig? = null
    private var onShake: (() -> Unit)? = null
    private var monitor: ShakeMonitorHandle? = null
    private var hostForeground = false

    /**
     * Задаёт конфиг и действие. Вызывается из `init`/`start` SDK и повторно из
     * `updateConfig`.
     *
     * Монитор пересоздаётся, только когда поменялось что-то, от чего зависит сам
     * детектор: чувствительность задаётся конструктором [ShakeAlgorithm], и менять
     * её на живом инстансе мы не даём — иначе накопленный буфер пиков окажется
     * посчитан по двум разным порогам.
     *
     * Повтор с теми же параметрами тряски монитор НЕ трогает. Android-хост зовёт
     * `Snapbug.start()` из `onCreate`, а поворот экрана пересоздаёт Activity — то
     * есть `init()` приходит посреди самой тряски, которая этот поворот и вызвала.
     * Пересоздание монитора здесь выбрасывало бы уже набранные пики, и шейк в
     * приложении с автоповоротом почти никогда не набирал бы нужного числа.
     * Действие при этом обновляется всегда: монитор зовёт его через [onShake]
     * контроллера, а не держит свою копию.
     */
    fun configure(config: DebugFeedbackConfig, onShake: () -> Unit) {
        val previous = this.config
        this.config = config
        this.onShake = onShake
        if (previous == null || !previous.sameShakeSetup(config)) releaseMonitor()
        sync()
    }

    fun onHostForeground() {
        hostForeground = true
        sync()
    }

    fun onHostBackground() {
        hostForeground = false
        sync()
    }

    /** Показывать ли пользователю тоггл вообще. */
    fun isAvailable(): Boolean {
        val current = config ?: return false
        if (!current.enabled || !current.shakeToOpen) return false
        // Устройство без акселерометра: тоггл был бы кнопкой в никуда.
        return ensureMonitor()?.isSupported() ?: false
    }

    /**
     * Слушает ли монитор акселерометр прямо сейчас — то есть сработает ли тряска
     * в этот самый момент. В отличие от [isAvailable] (можно ли вообще предложить
     * тоггл: конфиг хоста + наличие сенсора) учитывает ЖИВОЕ состояние — тоггл
     * пользователя и foreground хоста, — те же условия, что [shouldRun] использует
     * для реального старта/остановки монитора.
     */
    fun isArmed(): Boolean = shouldRun() && (ensureMonitor()?.isSupported() ?: false)

    fun isToggleEnabled(): Boolean = preference.isEnabled()

    /**
     * Вернёт ли шейк спрятанный пузырь: хост разрешил шейк, сенсор есть, пользователь
     * не выключил тоггл. Пока это так, автостарт не показывает пузырь — его поднимает
     * тряска. Foreground не учитывается (в отличие от [isArmed]): вопрос «сможет ли»,
     * а не «слушает ли сейчас», и задают его из `onCreate`, когда хост ещё не резюмнут.
     */
    fun canRaiseOverlay(): Boolean = isAvailable() && preference.isEnabled()

    fun setToggleEnabled(value: Boolean) {
        preference.setEnabled(value)
        sync()
    }

    fun shutdown() {
        releaseMonitor()
        config = null
        onShake = null
    }

    private fun shouldRun(): Boolean {
        val current = config ?: return false
        return current.enabled &&
            current.shakeToOpen &&
            preference.isEnabled() &&
            hostForeground
    }

    private fun sync() {
        if (shouldRun()) ensureMonitor()?.start() else monitor?.stop()
    }

    private fun ensureMonitor(): ShakeMonitorHandle? {
        monitor?.let { return it }
        val current = config ?: return null
        if (onShake == null) return null
        // Через контроллер, а не захваченной лямбдой: `configure` с тем же конфигом
        // оставляет монитор жить, но действие обязано быть свежим (оно держит
        // текущую Activity хоста).
        val sensitivity = current.shakeSensitivity
        val created = monitorFactory(
            ShakeAlgorithm(sensitivity.thresholdG, sensitivity.requiredPeaks, deviceShakeThresholdScale()),
        ) { onShake?.invoke() }
        monitor = created
        return created
    }

    /**
     * Совпадает ли всё, от чего зависит работающий монитор. Сравнивать конфиги
     * целиком нельзя: в [DebugFeedbackConfig] лежат лямбды (`screenNameProvider`),
     * а хост создаёт их заново в каждом `onCreate` — такие конфиги не равны друг
     * другу никогда, и монитор пересоздавался бы на каждом повороте.
     */
    private fun DebugFeedbackConfig.sameShakeSetup(other: DebugFeedbackConfig): Boolean =
        enabled == other.enabled &&
            shakeToOpen == other.shakeToOpen &&
            shakeSensitivity == other.shakeSensitivity

    private fun releaseMonitor() {
        monitor?.stop()
        monitor = null
    }
}
