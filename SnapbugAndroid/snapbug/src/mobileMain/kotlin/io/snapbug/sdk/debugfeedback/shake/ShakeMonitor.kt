package io.snapbug.sdk.debugfeedback.shake

import io.snapbug.reportcore.ShakeAlgorithm

/**
 * Платформенная подписка на акселерометр. Скармливает сэмплы в [ShakeAlgorithm]
 * и дёргает `onShake`, когда тот распознал встряхивание.
 *
 * Здесь нет ни порогов, ни окон — вся логика в [ShakeAlgorithm]. Actual-реализации
 * обязаны подавать сэмплы с одного потока: [ShakeAlgorithm] не потокобезопасен.
 *
 * [start] и [stop] идемпотентны: повторный [start] при уже активной подписке
 * ничего не делает, [stop] на остановленной — тоже.
 */
internal expect class ShakeMonitor(
    algorithm: ShakeAlgorithm,
    onShake: () -> Unit,
) : ShakeMonitorHandle {
    /**
     * `false`, если на устройстве нет акселерометра — тогда фичу не предлагаем.
     * На Android `false` возвращается и когда контекст SDK ещё не инициализирован;
     * различить эти два случая с этой стороны нельзя.
     */
    override fun isSupported(): Boolean

    override fun start()

    override fun stop()
}

/**
 * То, что [ShakeController] требует от монитора. Нужен потому, что [ShakeMonitor] —
 * `expect class` и подменить его в тесте нельзя: контроллер принимает фабрику,
 * возвращающую этот интерфейс.
 */
internal interface ShakeMonitorHandle {
    fun isSupported(): Boolean
    fun start()
    fun stop()
}
