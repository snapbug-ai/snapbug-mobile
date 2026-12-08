package io.snapbug.sdk.debugfeedback.reports

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Scope «Отправить» шторки отчёта (SNA-268): отправка живёт дольше экрана, с которого её
 * начали. Экран шторки закрывают снаружи посреди сборки — iOS `updateConfig(enabled = false)`
 * → `hide()` → `dispose()`, Android `CLEAR_TASK` нового снимка уничтожает прежнюю шторку, — и
 * scope экрана отменял бы сборку пакета: отчёт, на который человек уже нажал «Отправить»,
 * пропадал вместе с временными файлами. Этот scope не отменяет никто; каждая отправка
 * заканчивается сама (сборка, итог, закрытие экрана, если он ещё жив).
 */
internal val reportSendScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
