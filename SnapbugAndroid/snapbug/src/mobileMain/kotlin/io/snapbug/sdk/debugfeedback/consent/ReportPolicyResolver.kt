package io.snapbug.sdk.debugfeedback.consent

import io.snapbug.annotation.report.DEFAULT_REPORT_DATA_POLICY
import io.snapbug.annotation.report.ReportDataCategory
import io.snapbug.annotation.report.ReportDataPolicy
import kotlinx.serialization.json.Json

internal object ReportPolicyResolver {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Приоритет: локальный override пользователя → центральная policy → хардкод-дефолты. */
    fun resolveSeed(store: ConsentStore): ReportDataPolicy =
        parse(store.loadOverrideJson())
            ?: parse(store.loadCentralPolicyJson())
            ?: DEFAULT_REPORT_DATA_POLICY

    fun saveOverride(store: ConsentStore, policy: ReportDataPolicy) =
        store.saveOverrideJson(json.encodeToString(ReportDataPolicy.serializer(), policy))

    /**
     * Записывает выбор пользователя, ТОЛЬКО если он отличается от показанного ему seed'а.
     *
     * Override перебивает центральную policy, поэтому запись на каждой отправке замораживала
     * набор категорий на первом же репорте: организация, ужесточившая policy позже, уже не
     * могла повлиять ни на одно устройство, которое хоть раз что-то отправило. Пользователь
     * при этом ничего не переключал — согласие «сохранялось» само.
     *
     * Возвращает `true`, если override был записан.
     */
    fun saveOverrideIfChanged(
        store: ConsentStore,
        seedChecks: Map<ReportDataCategory, Boolean>,
        currentChecks: Map<ReportDataCategory, Boolean>,
    ): Boolean {
        if (currentChecks == seedChecks) return false
        saveOverride(store, ConsentSelectionMapper.fromChecks(currentChecks).override)
        return true
    }

    fun saveCentral(store: ConsentStore, policy: ReportDataPolicy) =
        store.saveCentralPolicyJson(json.encodeToString(ReportDataPolicy.serializer(), policy))

    private fun parse(s: String?): ReportDataPolicy? =
        s?.let { runCatching { json.decodeFromString(ReportDataPolicy.serializer(), it) }.getOrNull() }
}
