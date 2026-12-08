package io.snapbug.sdk.debugfeedback.shake

import android.content.Context
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk

internal actual fun createShakePreference(): ShakePreference = AndroidShakePreference()

/**
 * Контекст спрашивается НА КАЖДЫЙ вызов, а не захватывается в конструкторе.
 * Причина: `ShakeController` рождается инициализатором свойства Kotlin-`object`-а
 * `SnapbugDebugFeedbackSdk`, то есть РАНЬШЕ тела `init()`, которое ставит
 * `applicationContext`. Захват в конструкторе означает `currentAppContext() == null`
 * всегда, навсегда: тоггл уезжает в in-memory и не переживает смерть процесса.
 * Тот же приём уже применён рядом: `sensorManager` в `ShakeMonitor.android.kt` —
 * пересчитываемое свойство, а не поле.
 *
 * [contextProvider] — шов для теста: только через него можно проверить, что провайдер
 * опрашивается на каждом вызове, без Robolectric и настоящего Context.
 */
internal class AndroidShakePreference(
    private val contextProvider: () -> Context? = { SnapbugDebugFeedbackSdk.currentAppContext() },
) : ShakePreference {

    // Один держатель на инстанс, а не новый на вызов: пока контекста нет, значение
    // обязано оставаться связным в пределах процесса.
    private val fallback = InMemoryShakePreference()

    private fun prefs() = contextProvider()
        ?.getSharedPreferences("snapbug_shake", Context.MODE_PRIVATE)

    override fun isEnabled(): Boolean =
        prefs()?.getBoolean(SHAKE_PREFERENCE_KEY, true) ?: fallback.isEnabled()

    override fun setEnabled(value: Boolean) {
        val prefs = prefs()
        if (prefs == null) {
            fallback.setEnabled(value)
            return
        }
        prefs.edit().putBoolean(SHAKE_PREFERENCE_KEY, value).apply()
    }
}
