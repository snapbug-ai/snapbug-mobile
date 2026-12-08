package io.snapbug.sdk.debugfeedback.reports

/**
 * Галочка «Автопилот» на экране отправки отчёта — выбор человека с устройством, переживает перезапуск.
 * Включена — прогон «Починить» по отчёту принимает план сам; выключена — вопросы, план и приёмка
 * приходят в приложение (Issues). Учитывается, только если в проекте включён автозапуск «Починить».
 *
 * Дефолт при отсутствии записи — `false`: решения остаются за человеком, пока он сам не выберет иначе.
 */
internal interface AutopilotPreference {
    fun isEnabled(): Boolean
    fun setEnabled(value: Boolean)
}

internal expect fun createAutopilotPreference(): AutopilotPreference

/** Один на процесс: экран отправки пишет, [ReportDraftFactory] читает при сборке отчёта. */
internal val reportAutopilot: AutopilotPreference by lazy { createAutopilotPreference() }

/** Тест-шов: без платформенного хранилища. */
internal class InMemoryAutopilotPreference(initial: Boolean = false) : AutopilotPreference {
    private var value = initial
    override fun isEnabled(): Boolean = value
    override fun setEnabled(value: Boolean) {
        this.value = value
    }
}

internal const val AUTOPILOT_PREFERENCE_KEY = "report_autopilot_enabled"
