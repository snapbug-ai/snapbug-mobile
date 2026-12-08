package io.snapbug.sdk.debugfeedback.shake

/**
 * Device-local персист пользовательского тоггла «шейк открывает Snapbug».
 * Живёт рядом с конфигом хоста, но независимо от него: хост задаёт потолок
 * (`DebugFeedbackConfig.shakeToOpen`), а это — выбор человека с устройством.
 *
 * Дефолт при отсутствии записи — `true`: фича должна работать из коробки.
 */
internal interface ShakePreference {
    fun isEnabled(): Boolean
    fun setEnabled(value: Boolean)
}

internal expect fun createShakePreference(): ShakePreference

/** Тест-шов: позволяет гонять [ShakeController] без платформенного хранилища. */
internal class InMemoryShakePreference(initial: Boolean = true) : ShakePreference {
    private var value = initial
    override fun isEnabled(): Boolean = value
    override fun setEnabled(value: Boolean) {
        this.value = value
    }
}

internal const val SHAKE_PREFERENCE_KEY = "shake_to_open_enabled"
