package io.snapbug.sdk.debugfeedback.overlay

/**
 * Виден ли плавающий пузырь прямо сейчас (SNA-271). Общее правило Android и iOS.
 *
 * По умолчанию пузыря на экране нет: шейк, действие уведомления и ярлык на иконке сразу
 * открывают шторку отчёта. Пузырь появляется только на время записи экрана — красный, с
 * таймером, тап — стоп — и уходит, когда запись кончилась. [alwaysShowBubble] (опция хоста
 * `alwaysShowBubble`) держит его на экране всегда, как до SNA-271.
 *
 * В обоих режимах пузырь прячется, пока спереди свой экран Snapbug ([snapbugScreenInFront]:
 * шторка, редактор, «Задачи», «Спросить AI»…) — системный оверлей иначе перекрывает их
 * кнопки (на Galaxy S10 пузырь лёг на ✕ шторки), — и на время снимка ([capturing]), чтобы не
 * попасть в кадр.
 */
internal fun bubbleVisible(
    alwaysShowBubble: Boolean,
    isRecording: Boolean,
    snapbugScreenInFront: Boolean,
    capturing: Boolean = false,
): Boolean = (alwaysShowBubble || isRecording) && !snapbugScreenInFront && !capturing

/**
 * Взводить ли удержания пузыря (0,5 с — снимок, 2 с — запись). Только у пузыря в покое: во время
 * записи касание — это тап (стоп) или перетаскивание, ни снимок, ни вторая запись посреди неё не
 * нужны. В режиме по умолчанию пузырь виден только во время записи, так что удержания живут лишь
 * в режиме «пузырь всегда на экране».
 */
internal fun bubbleHoldGesturesEnabled(isRecording: Boolean): Boolean = !isRecording

/**
 * Показан ли пузырь в покое (без записи) — «режим всегда на экране» в [bubbleVisible].
 *
 * Хост просит [alwaysShowBubble] — или шейк не может открыть отчёт ([shakeCanOpenReport] = `false`:
 * хост выключил `shakeToOpen`, человек выключил тоггл шейка в шторке, нет акселерометра). Без
 * шейка у многих хостов входа в Snapbug не остаётся вовсе: на iOS у RN/Flutter нет quick action,
 * на Android ярлык можно выключить (`registerHomeScreenShortcut = false`), а уведомления без
 * `POST_NOTIFICATIONS` не видно. Тогда пузырь — единственный вход, и он на экране, как до SNA-271.
 * Тоггл шейка меняется на ходу — правило читается при каждом решении о видимости.
 */
internal fun bubbleShownWhenIdle(alwaysShowBubble: Boolean, shakeCanOpenReport: Boolean): Boolean =
    alwaysShowBubble || !shakeCanOpenReport

/**
 * Нужно ли разрешение «поверх других окон» уже при старте оверлея (Android `SYSTEM_ALERT_WINDOW`).
 * Только когда пузырь показан и в покое ([bubbleShownWhenIdle]); иначе его рисовать нечего до
 * первой записи, а шейк, уведомление и ярлык открывают шторку без него. Сервис оверлея
 * стартует в любом случае — без разрешения просто не рисуется пузырь.
 */
internal fun overlayPermissionNeededAtStart(alwaysShowBubble: Boolean, shakeCanOpenReport: Boolean): Boolean =
    bubbleShownWhenIdle(alwaysShowBubble, shakeCanOpenReport)

/**
 * Свежа ли отложенная точка входа (ярлык, кнопка уведомления): действие ждёт резюма хоста, но
 * если тот так и не резюмнулся вовремя (запуск хоста не удался, человек ушёл), оно не должно
 * сработать через минуты при случайном возврате в приложение.
 */
internal fun pendingEntryFresh(createdAtMs: Long, nowMs: Long, ttlMs: Long = PENDING_ENTRY_TTL_MS): Boolean =
    nowMs >= createdAtMs && nowMs - createdAtMs <= ttlMs

/** Сколько отложенная точка входа ждёт резюма хоста: холодный старт приложения укладывается. */
internal const val PENDING_ENTRY_TTL_MS = 8_000L
