package io.snapbug.sdk.debugfeedback.internal

/**
 * Localized strings for the debug-feedback SDK overlay.
 *
 * The en/ru table lives here rather than in the platform actuals: it used to be duplicated
 * verbatim in both, and the copies drifted — an overlay string translated on one platform
 * silently stayed English on the other. Only locale detection is genuinely platform-specific.
 */
internal object Strings {
    /**
     * Test seam: forces the Russian column regardless of the platform locale.
     *
     * Without it a host test can only ever observe the English column, which makes the
     * one defect worth guarding — a string that silently stays English on a Russian
     * device — structurally unobservable. `null` (the default) defers to the platform.
     */
    internal var forceRussianForTests: Boolean? = null

    private val useRussian: Boolean get() = forceRussianForTests ?: isRussianLocale

    private fun localized(en: String, ru: String): String = if (useRussian) ru else en

    val arrowComment get() = localized("Arrow comment", "Комментарий к стрелке")
    val addCommentHint get() = localized("Add a comment (optional)", "Добавьте комментарий (необязательно)")
    val add get() = localized("Add", "Добавить")
    val skip get() = localized("Skip", "Пропустить")
    val addText get() = localized("Add text", "Добавить текст")
    val enterText get() = localized("Enter text", "Введите текст")
    val cancel get() = localized("Cancel", "Отмена")
    val describeIssue get() = localized("Describe the issue...", "Опишите проблему...")

    val builds get() = localized("Builds", "Сборки")
    val notInitialized get() = localized(
        "Snapbug not initialized.\nMake sure install(SnapbugDebugFeedback) is called.",
        "Snapbug не инициализирован.\nУбедитесь, что вызван install(SnapbugDebugFeedback).",
    )
    val connectingDesktop get() = localized("Connecting to Desktop…", "Подключение к десктопу…")
    val noBuilds get() = localized("No builds available.", "Нет доступных сборок.")
    val noBuildsHint get() = localized(
        "Process a Debug Feedback task with AI first,\nthen builds will appear here.",
        "Сначала обработайте задачу Debug Feedback с помощью AI,\nзатем сборки появятся здесь.",
    )
    val buildingApk get() = localized("Building APK...", "Сборка APK...")
    val buildApk get() = localized("Build APK", "Собрать APK")
    val changelog get() = localized("Changelog", "Список изменений")
    val downloadInstall get() = localized("Download & Install", "Скачать и установить")
    val downloadingBuild get() = localized("Downloading build…", "Скачивание сборки…")
    val downloadFailed get() = localized("Download failed", "Ошибка скачивания")

    val extractedFrames get() = localized("Extracted frames (tap to annotate)", "Извлечённые кадры (нажмите для аннотации)")
    val transcriptEditable get() = localized("Transcript (editable)", "Транскрипция (редактируемая)")
    val transcriptPlaceholder get() = localized("Voice transcription from the video", "Голосовая транскрипция из видео")
    val description get() = localized("Description", "Описание")
    val descriptionPlaceholder get() = localized("What is broken? What did you expect?", "Что сломалось? Что вы ожидали?")
    val send get() = localized("Send", "Отправить")
    val autopilot get() = localized("Autopilot", "Автопилот")
    val decisionNeeded get() = localized("Your decision is needed", "Нужно ваше решение")
    val decisionAnswer get() = localized("Answer", "Ответить")
    fun decisionGate(gate: String): String = when (gate) {
        "gate0" -> localized("The agent has questions about the report", "Агент задал вопросы по отчёту")
        "gate1" -> localized("The agent proposes a fix plan", "Агент предлагает план исправления")
        "gate2" -> localized("The fix is ready — accept the result", "Исправление готово — примите результат")
        "limit" -> localized("Out of attempts — decide what is next", "Попытки кончились — решите, что дальше")
        else -> localized("The run is waiting for you", "Прогон ждёт вашего ответа")
    }
    val autopilotHint get() = localized(
        "Fix without asking: questions and the plan are accepted automatically",
        "Чинить без вопросов: вопросы и план принимаются сами",
    )
    val tapMarkHint get() = localized(
        "Tap Mark while the video is playing to capture key moments.",
        "Нажимайте «Отметить» во время воспроизведения видео для захвата ключевых моментов.",
    )
    val remove get() = localized("Remove", "Удалить")
    val pause get() = localized("Pause", "Пауза")
    val play get() = localized("Play", "Воспроизвести")
    val mark get() = localized("Mark +", "Отметить +")
    val prepare get() = localized("Prepare \u2192", "Подготовить \u2192")

    val cameraPermissionRequired get() = localized(
        "Camera permission is required to scan QR codes",
        "Для сканирования QR-кодов необходим доступ к камере",
    )
    val cameraFailed get() = localized("Failed to start camera", "Не удалось запустить камеру")
    val cameraUsageDescriptionMissing get() = localized(
        "QR scanning is unavailable: the app has no NSCameraUsageDescription in Info.plist. " +
            "Add it, or enter the room code manually.",
        "Сканирование QR недоступно: в Info.plist приложения нет NSCameraUsageDescription. " +
            "Добавьте ключ или введите код комнаты вручную.",
    )

    val screenshotFailed get() = localized("Screenshot failed", "Не удалось сделать скриншот")
    val screenshotCaptured get() = localized("Screenshot captured", "Скриншот сделан")
    val micPermissionRequired get() = localized("Mic permission required", "Требуется разрешение на микрофон")
    val micPermissionDenied get() = localized("Microphone permission denied", "Доступ к микрофону запрещён")
    val transcriptionFailed get() = localized(
        "Couldn't recognise the recording",
        "Не удалось распознать запись",
    )
    val recordingStartFailed get() = localized("Failed to start recording", "Не удалось начать запись")
    val noActivityBound get() = localized("Snapbug: no activity bound", "Snapbug: активность не привязана")
    val screenRecordingDenied get() = localized("Screen recording denied", "Запись экрана отклонена")
    val recordingFileNotFound get() = localized("Recording file not found", "Файл записи не найден")
    val noActiveRecording get() = localized("No active recording", "Нет активной записи")
    val processingVideo get() = localized(
        "Processing video... this can take up to 30 seconds",
        "Обработка видео... это может занять до 30 секунд",
    )
    val videoFileNotFound get() = localized("Video file not found", "Видеофайл не найден")
    val desktopDraftUnavailable get() = localized(
        "Desktop draft not available, sending directly",
        "Черновик десктопа недоступен, отправка напрямую",
    )
    val sendingFeedback get() = localized("Sending feedback...", "Отправка отзыва...")
    val notConnected get() = localized("Snapbug not connected", "Snapbug не подключён")
    val sendingVideo get() = localized("Sending video...", "Отправка видео...")
    val requestingPermissions get() = localized("Requesting permissions...", "Запрос разрешений...")
    val recording get() = localized("\u2B1B Recording...", "\u2B1B Запись...")
    val stop get() = localized("Stop", "Стоп")

    val menuStop get() = localized("Stop", "Стоп")
    val menuRecord get() = localized("Record", "Запись")
    val menuScreenshot get() = localized("Screenshot", "Скриншот")
    val menuVoiceNote get() = localized("Voice note", "Голосовая заметка")

    /** Описание отчёта-заметки: текст демон добавит сам, распознав звук. */
    val voiceNoteDescription get() = localized("Voice note", "Голосовая заметка")
    val voiceNoteRecordingHint
        get() = localized(
            "Recording — tap the button to finish",
            "Идёт запись — нажмите на кнопку, чтобы закончить",
        )
    val menuBuilds get() = localized("Builds", "Сборки")
    val menuIssues get() = localized("Issues", "Задачи")
    val menuScanQr get() = localized("Scan QR", "Сканировать QR")
    val menuConnect get() = localized("Connect", "Подключить")
    val menuDisconnect get() = localized("Disconnect", "Отключить")
    val menuAskAi get() = localized("Ask AI", "Спросить AI")
    val menuClose get() = localized("Close", "Закрыть")

    val menuShakeOn get() = localized("Shake: on", "Шейк: вкл")
    val menuShakeOff get() = localized("Shake: off", "Шейк: выкл")
    val overlayHiddenShakeHint
        get() = localized(
            "Button hidden. Shake the device to bring it back.",
            "Кнопка скрыта. Потрясите устройство, чтобы вернуть её.",
        )
    val overlayHiddenShortcutHint
        get() = localized(
            "Button hidden. Long-press the app icon to reopen it.",
            "Кнопка скрыта. Откройте её долгим нажатием на иконку приложения.",
        )
    val overlayHiddenNoRecoveryHint
        get() = localized(
            "Button hidden. No way to bring it back right now.",
            "Кнопка скрыта. Сейчас её никак не вернуть.",
        )

    // Report sheet (SNA-268): the bubble tap opens it instead of the old menu.
    val sheetTitle get() = localized("Report a problem", "Сообщить о проблеме")
    val sheetDescribe get() = localized("What went wrong?", "Что пошло не так?")
    val sheetMarkUp get() = localized("Mark up", "Отметить")
    /** Подпись под кадром видео в шторке: тап открывает просмотр с ключевыми моментами. */
    val sheetVideoMarkUp get() = localized("Key moments", "Моменты")
    val sheetRecordVideo get() = localized("Record video", "Записать видео")
    /** Плашка видео-шторки: к отчёту уже приложено записанное видео. */
    val sheetVideoAttached get() = localized("Video added", "Видео добавлено")
    /** Подпись под полем шторки, пока десктоп распознаёт запись. */
    val sheetTranscribing get() = localized("Recognising…", "Распознаём…")
    val sheetShake get() = localized("Shake to report", "Встряхнуть, чтобы сообщить")
    /** Кнопка редактора разметки, открытого из шторки: вернуться к шторке с отметками. */
    val sheetDone get() = localized("Done", "Готово")

    val roomCodeTitle get() = localized("Connect to Desktop", "Подключение к десктопу")
    val roomCodeHint get() = localized("Enter 6-digit code", "Введите 6-значный код")
    val roomCodeConnect get() = localized("Connect", "Подключить")
    val connected get() = localized("Connected", "Подключено")
    val roomNotFound get() = localized(
        "Room not found — check the code on your computer",
        "Комната не найдена — проверьте код на компьютере",
    )
    val connecting get() = localized("Connecting...", "Подключение...")

    val connectSetupIntro get() = localized(
        "The inspector runs on your computer",
        "Инспектор запускается на компьютере",
    )
    val connectSetupStep1 get() = localized(
        "Install Snapbug on your computer — snapbug.ai/get",
        "Установите Snapbug на компьютер — snapbug.ai/get",
    )
    val connectSetupStep2 get() = localized(
        "Open it — a 6-digit code appears",
        "Откройте приложение — появится 6-значный код",
    )
    val connectSetupStep3 get() = localized(
        "Enter the code below",
        "Введите код ниже",
    )
    val connectGetUrl get() = "https://snapbug.ai/get"

    // Project key (lobby): the phone pairs itself with the team's desktop, no code needed.
    val lobbyWaitingShort get() = localized("Waiting for desktop", "Ждём десктоп")
    val lobbyOfflineShort get() = localized("No connection", "Нет связи")
    val lobbyIntro get() = localized(
        "This app connects to your team by its project key",
        "Приложение подключается к команде по ключу проекта",
    )
    val lobbyStatusConnecting get() = localized("Reaching your team…", "Подключаемся к команде…")
    val lobbyStatusWaiting get() = localized(
        "Your team sees this phone. Waiting for a desktop to take it",
        "Команда видит телефон. Ждём, когда десктоп возьмёт его",
    )
    val lobbyStatusConnected get() = localized("Connected to your team's desktop", "Подключено к десктопу команды")
    val lobbyStatusOffline get() = localized(
        "No connection to the Snapbug server — check the internet",
        "Нет связи с сервером Snapbug — проверьте интернет",
    )
    val lobbyStatusManual get() = localized(
        "Connected by a code — the team connection is paused",
        "Подключено по коду — подключение команды на паузе",
    )
    val lobbyManualHint get() = localized("Or enter a code from a desktop", "Или введите код с десктопа")
    val lobbyForgetManual get() = localized("Back to team connection", "Вернуться к подключению команды")

    val issuesTitle get() = localized("Issues", "Задачи")
    val issuesEmpty get() = localized("No issues yet", "Пока нет задач")
    val issuesEmptyHint get() = localized(
        "Tap the floating button in your app to create your first report.",
        "Тапните плавающую кнопку в приложении, чтобы создать первый отчёт.",
    )
    val issuesShare get() = localized("Share", "Поделиться")

    /** Пункт меню отчёта: пакет целиком файлом `sb_*.zip` — его можно перетащить в окно десктопа. */
    val issuesShareReport get() = localized("Share report", "Поделиться отчётом")

    /** Пункт меню отчёта: только картинка (отрисованная копия первого скриншота). */
    val issuesShareScreenshot get() = localized("Share screenshot", "Поделиться скриншотом")

    val issuesShareReportConfirmTitle get() = localized("Share the whole report?", "Поделиться всем отчётом?")

    /**
     * Предупреждение перед отдачей пакета наружу. [categories] — согласованные категории данных
     * через запятую, по-человечески; `null` — кроме скриншотов, видео и описания, в пакете ничего нет.
     */
    fun issuesShareReportWarning(categories: String?): String = if (categories == null) {
        localized(
            "The file contains the whole report: screenshots, video and description. " +
                "Send it only to people you trust.",
            "В файле весь отчёт: скриншоты, видео и описание. Отправляйте только тем, кому доверяете.",
        )
    } else {
        localized(
            "The file contains the whole report: screenshots, video, description and data: $categories. " +
                "Send it only to people you trust.",
            "В файле весь отчёт: скриншоты, видео, описание и данные: $categories. " +
                "Отправляйте только тем, кому доверяете.",
        )
    }

    /** Дополнение к предупреждению, если в отчёте есть размытие: в пакете лежит и исходный скриншот. */
    val issuesShareReportBlurWarning get() = localized(
        "Blur is not applied to the original screenshot in the file — what you hid will be visible.",
        "Размытие в файле не применено к исходному скриншоту — скрытое будет видно.",
    )

    /** Копию пакета для «Поделиться» сделать не удалось (чаще всего — нет места). */
    val issuesShareFailed get() = localized(
        "Couldn't prepare the file to share. The report may have been deleted, or the device is low on space.",
        "Не удалось подготовить файл. Возможно, отчёт удалён или на устройстве не хватает места.",
    )
    val issuesSendToDesktop get() = localized("Send to Desktop", "Отправить на десктоп")
    val issuesSendAll get() = localized("Send All", "Отправить все")
    val issuesDelete get() = localized("Delete", "Удалить")
    val issuesSent get() = localized("Sent", "Отправлено")
    val issuesNotSent get() = localized("Not sent", "Не отправлено")

    // Flow stage badge (delivered reports) — see FlowStatusUi.flowStageLabel.
    val flowInInbox get() = localized("In inbox", "Во входящих")
    val flowInProgress get() = localized("In progress", "В работе")
    val flowWaiting get() = localized("Waiting for you", "Ждёт ответа")
    val runQuestionsTitle get() = localized("Questions before planning", "Вопросы перед планом")
    val runPlanTitle get() = localized("The plan is ready", "План готов")
    val runAcceptTitle get() = localized("Ready for review", "Готово к приёмке")
    val runLimitTitle get() = localized("Out of attempts", "Попытки кончились")
    val runAnswerHint get() = localized("Your answer", "Ваш ответ")
    val runCommentHint get() = localized("Comment (needed to send back)", "Комментарий (нужен, чтобы вернуть)")
    val runSendAnswers get() = localized("Answer", "Ответить")
    val runSkip get() = localized("Skip", "Пропустить")
    val runApprove get() = localized("Approve", "Принять")
    val runReject get() = localized("Send back", "Вернуть")
    val runFix get() = localized("Small fix", "Мелкая правка")
    val runAcceptAsIs get() = localized("Accept as is", "Принять как есть")
    val managerTitle get() = localized("Run manager", "Менеджер прогона")
    val managerHint get() = localized("Ask about the run…", "Спросите о прогоне…")
    val managerApply get() = localized("Apply", "Применить")
    val managerDismiss get() = localized("Dismiss", "Отклонить")
    val managerCommandOnComputer get() = localized("Run the command on the computer", "Команду запускайте на компьютере")
    val flowDone get() = localized("Done", "Готово")
    val flowStopped get() = localized("Stopped", "Остановлено")
    val flowCancelled get() = localized("Cancelled", "Отменено")
    val flowDismissed get() = localized("Dismissed", "Отклонено")
    val issuesOnDevice get() = localized("On device", "На устройстве")

    /** Отчёт прямо сейчас уходит на десктоп очередью. */
    val issuesSending get() = localized("Sending…", "Отправляется…")

    /** Пакет отчёта не читается: его можно только удалить. */
    val issuesCorrupt get() = localized("Damaged", "Повреждён")

    /** Заголовок повреждённого отчёта: описания и типа у него нет. */
    val issuesUnreadable get() = localized("Unreadable report", "Отчёт не читается")

    /** Неотправленные отчёты одни занимают больше лимита хранилища. */
    val issuesLowSpaceWithPending get() = localized(
        "Low storage: some reports haven't been sent yet",
        "Мало места, есть неотправленные отчёты",
    )

    // Причина последней неудачной отправки — по коду отказа десктопа (см. `sendFailureOf`).
    // Сырой текст ошибки пользователю не показывается.
    val issuesFailureTooLarge get() =
        localized("The report is too large for the desktop", "Отчёт слишком большой для десктопа")
    val issuesFailureDiskFull get() = localized("The desktop is out of disk space", "На десктопе нет места")
    val issuesFailureDesktopOutdated get() = localized(
        "The desktop app is outdated, please update it",
        "Приложение на десктопе устарело, обновите его",
    )
    val issuesFailureRejected get() = localized("The desktop rejected the report", "Десктоп отклонил отчёт")
    val issuesFailureDesktopError get() = localized("Error on the desktop side", "Ошибка на стороне десктопа")
    val issuesFailureTransfer get() = localized(
        "Transfer failed, will retry when connected",
        "Ошибка передачи, повторим при подключении",
    )

    val reportDataTitle get() = localized("Report data", "Данные к отчёту")
    val categoryScreenshot get() = localized("Screenshot", "Скриншот")
    val categoryAnalytics get() = localized("Analytics", "Аналитика")
    val categoryCrash get() = localized("Crash reporter data", "Данные краш-репортера")
    val categoryLogs get() = localized("Logs", "Логи")
    val categoryNetwork get() = localized("Network request bodies", "Тела сетевых запросов")
    val categoryPrefs get() = localized("SharedPreferences", "SharedPreferences")

    val hintTitle get() = localized("Draw an arrow", "Нарисуйте стрелку")
    val hintSubtitle get() = localized(
        "Swipe across the screenshot to point at the problem",
        "Проведите пальцем по скриншоту, чтобы указать на проблему",
    )
    val hintDismiss get() = localized("Tap anywhere to start", "Нажмите в любом месте, чтобы начать")
    val dontAskAgain get() = localized("Don't ask again", "Больше не спрашивать")

    // Annotation list / edit dialog. Wordings match RecorderApp's values-ru so the same
    // screen reads identically whether it is opened from the SDK overlay or the recorder.
    val editCommentTitle get() = localized("Edit comment", "Редактировать комментарий")
    val commentPlaceholder get() = localized("Comment", "Комментарий")
    val commentOptionalPlaceholder get() = localized("Comment (optional)", "Комментарий (необязательно)")
    val save get() = localized("Save", "Сохранить")
    val typeArrow get() = localized("Arrow", "Стрелка")
    val typeRectangle get() = localized("Rectangle", "Прямоугольник")
    val typeBlur get() = localized("Blur", "Размытие")
    val typeText get() = localized("Text", "Текст")
    val addLabel get() = localized("Add label", "Добавить подпись")
    val edit get() = localized("Edit", "Изменить")
    val issueSavedSending get() =
        localized("Issue saved — sending to Desktop…", "Отчёт сохранён — отправляем на десктоп…")
    val issueSavedNotConnected get() =
        localized("Issue saved — not connected to Desktop", "Отчёт сохранён — нет связи с десктопом")

    /** Пакет отчёта не собран (нет места, SDK выключен, хранилище недоступно). */
    val reportSaveFailed get() =
        localized("Couldn't save the report", "Не удалось сохранить отчёт")

    val askAiEmptyTitle get() = localized("Ask anything about your app", "Спросите что угодно о вашем приложении")
    val askAiEmptyHint get() = localized(
        "AI will read the project source code\nand answer your question",
        "AI прочитает исходный код проекта\nи ответит на ваш вопрос",
    )
    val askAiPlaceholder get() = localized("Ask a question...", "Задайте вопрос...")

    // Task detail (issue → inspector status).
    val taskDetailTitle get() = localized("Task", "Задача")
    val taskNotFoundOnDevice get() = localized("Task not found on this device.", "Задача не найдена на устройстве.")
    val annotationsHeader get() = localized("Annotations", "Аннотации")
    val inspectorStatusTitle get() = localized("Inspector status", "Статус в инспекторе")
    val reportNotSentYet get() = localized(
        "This report hasn't been sent to the inspector yet. Send it from the issues list while the device is connected — the analysis status will appear here.",
        "Репорт ещё не отправлен в инспектор. Отправьте его из списка задач, когда устройство подключено, — здесь появится статус анализа.",
    )
    val noInspectorConnection get() = localized(
        "No connection to the inspector. The analysis status will appear once connected.",
        "Нет подключения к инспектору. Статус анализа появится после подключения.",
    )
    val requestingStatus get() = localized("Requesting status…", "Запрашиваем статус…")
    val inspectorNoResponse get() = localized("Inspector didn't respond.", "Инспектор не ответил.")
    val retry get() = localized("Retry", "Повторить")
    val changesTitle get() = localized("Changes", "Изменения")
    val transcriptTitle get() = localized("What was said", "Что сказано")
    val stepsToReproduceTitle get() = localized("Steps to reproduce", "Шаги воспроизведения")
    val qaNotesTitle get() = localized("QA notes", "QA-заметки")
    val mediaVoice get() = localized("Voice", "Голос")
    fun mediaVoiceMark(mark: Int) = localized("Voice $mark", "Голос $mark")
    val logTitle get() = localized("Log", "Лог")
    val deviceReproTitle get() = localized("Bug on the device", "Баг на устройстве")
    val deviceVerifyTitle get() = localized("Fix on the device", "Фикс на устройстве")
    fun deviceVerdict(verdict: String) = when (verdict) {
        "reproduced" -> localized("reproduced", "воспроизведён")
        "not_reproduced" -> localized("didn't reproduce", "не воспроизвёлся")
        "passed" -> localized("confirmed", "подтверждён")
        "blocking" -> localized("has issues", "есть замечания")
        else -> localized("couldn't check", "проверить не удалось")
    }
    val installFix get() = localized("Install fix", "Установить фикс")
    val fixReadyTitle get() = localized("Fix ready", "Фикс готов")
    val fixReadyHint get() = localized(
        "The computer builds the fixed app and installs it on this phone.",
        "Компьютер соберёт исправленное приложение и поставит его на этот телефон.",
    )
    val installFixRunning get() = localized("Installing…", "Устанавливаем…")
    val installLogTitle get() = localized("Build log", "Лог сборки")
    val fixBuilding get() = localized("Building…", "Собираем…")
    fun fixDownloading(percent: Int) = localized("Downloading $percent %", "Скачиваем $percent %")
    val fixOpenInstaller get() = localized("Open installer", "Открыть установщик")
    val fixOpeningInstaller get() = localized(
        "Opening the system installer — confirm the update there.",
        "Открываем установщик — подтвердите обновление в нём.",
    )
    val fixAllowInstall get() = localized("Allow installing", "Разрешить установку")
    val fixNeedsPermission get() = localized(
        "Allow this app to install apps in the settings, then come back here.",
        "Разрешите этому приложению устанавливать приложения в настройках и вернитесь сюда.",
    )
    fun fixApkDownloadFailed(reason: String) = localized(
        "Couldn't download the build from the computer: $reason",
        "Не удалось скачать сборку с компьютера: $reason",
    )
    val fixApkInstallerFailed get() = localized(
        "Couldn't open the system installer.",
        "Не удалось открыть системный установщик.",
    )
    val fixApkSignatureHint get() = localized(
        "The build is signed with the computer's debug key. If Android says \"App not installed\", " +
            "the app on this phone has a different signature — uninstall it and install the fix again.",
        "Сборка подписана debug-ключом компьютера. Если Android пишет «Приложение не установлено», " +
            "приложение на телефоне подписано другим ключом — удалите его и поставьте фикс заново.",
    )

    // Ask AI screen
    val askAiScreenshotAttached get() = localized("Screenshot attached", "Скриншот прикреплён")
    val askAiThinking get() = localized("Thinking...", "Думаю...")
    val askAiBranch get() = localized("Branch", "Ветка")
    val askAiNewChat get() = localized("New chat", "Новый чат")
    val askAiHistory get() = localized("Chats", "Чаты")
    val askAiStop get() = localized("Stop", "Остановить")
    val flowDown get() = localized(
        "Snapbug Fix isn't running on the computer — open it and try again.",
        "Snapbug Fix не запущен на компьютере — откройте его и повторите.",
    )
    val flowNotFound get() = localized(
        "Not found in this app's project on the computer.",
        "Не найдено в проекте этого приложения на компьютере.",
    )
    val flowNotAllowed get() = localized(
        "Not allowed from the phone — do it on the computer.",
        "С телефона так нельзя — сделайте это на компьютере.",
    )
    val flowChatWithEdits get() = localized(
        "This chat can change code — reply to it on the computer.",
        "В этом чате агент меняет код — отвечайте в него с компьютера.",
    )
    fun flowError(code: String) = when (code) {
        "flow-down" -> flowDown
        "not-found" -> flowNotFound
        "not-allowed" -> flowNotAllowed
        else -> code
    }
    val askAiNotConnected get() = localized(
        "Not connected to the desktop. Tap Connect, then try again.",
        "Нет связи с десктопом. Нажмите «Подключить» и повторите.",
    )

    // Audio state on the annotation / feedback screens
    val noAudio get() = localized("No audio", "Без звука")
    val recordingShort get() = localized("Recording…", "Запись…")
    /** Подпись живого графика записи голоса (SNA-272): «● Запись 0:07». */
    val voiceRecording get() = localized("Recording", "Запись")
    fun audioSize(kilobytes: Long) = localized("Audio: $kilobytes KB", "Аудио: $kilobytes КБ")
    /** Подсказка на плашке записи экрана аннотации: одна отметка на клип. */
    val annotationVoiceHint get() = localized(
        "Speak and draw one mark — then tap Next mark",
        "Говорите и нарисуйте одну отметку — потом «Следующая отметка»",
    )
    /** Адресат клипа: номер отметки; ✓ — отметка в клипе уже нарисована. */
    fun annotationVoiceTarget(number: Int, claimed: Boolean = false) =
        if (claimed) localized("→ mark $number ✓", "→ отметка $number ✓") else localized("→ mark $number", "→ отметка $number")
    /** Кнопка плашки: закрыть клип и сразу начать новый. */
    val annotationVoiceNext get() = localized("Next mark", "Следующая отметка")
    fun audioAttached(duration: String) = localized("Audio $duration", "Аудио $duration")

    // Update banner
    fun updateAvailable(version: String) =
        localized("Snapbug $version available", "Доступен Snapbug $version")
    val update get() = localized("Update", "Обновить")

    // Build details
    val buildBranch get() = localized("Branch", "Ветка")
    val buildCommit get() = localized("Commit", "Коммит")
    val buildDuration get() = localized("Duration", "Длительность")

    // Foreground-service notifications. These sit in the system shade of the
    // host app, so an English-only one is as visible as any in-app string.
    val bubbleNotificationTitle get() = localized("Snapbug: report a bug", "Snapbug: сообщить об ошибке")
    // SNA-271: no bubble by default — the notification is the way in without a shake.
    val bubbleNotificationText get() = localized("Tap here or shake the phone", "Нажмите сюда или встряхните телефон")
    val recordingNotificationTitle get() = localized("Recording screen", "Запись экрана")
    val recordingNotificationText get() = localized("Tap Stop to finish", "Нажмите «Стоп», чтобы завершить")
    val recordingNotificationChannel get() = localized("Debug Feedback recording", "Запись Debug Feedback")

    // App-icon quick action (long-press the launcher icon)
    val shortcutLongLabel get() = localized("Report a bug", "Сообщить об ошибке")

    // SNA-271: the bubble is drawn only while recording — and needs «display over other apps».
    val recordNeedsOverlayPermission
        get() = localized(
            "Allow \u201cDisplay over other apps\u201d: while recording, the Stop button floats over the app.",
            "Разрешите показ поверх других приложений: во время записи кнопка «Стоп» висит над приложением.",
        )

    // Accessibility labels — read aloud by TalkBack, so they need translating too.
    val a11yBack get() = localized("Back", "Назад")
    val a11yDismiss get() = localized("Dismiss", "Закрыть")
    val a11yRefresh get() = localized("Refresh", "Обновить")
    val a11yRemove get() = localized("Remove", "Удалить")
    val a11ySend get() = localized("Send", "Отправить")
    val a11yAttachedScreenshot get() = localized("Attached screenshot", "Прикреплённый скриншот")
    val a11yMore get() = localized("More", "Ещё")
    val a11yUndo get() = localized("Undo", "Отменить")
    val a11yRecordVoice get() = localized("Record voice", "Записать голос")
    val a11yStopVoice get() = localized("Stop recording", "Остановить запись")
    val a11yRecordVideo get() = localized("Record video", "Записать видео")
    val a11yWarning get() = localized("Warning", "Внимание")

    // Report type — the Issues row title when the report has no description.
    val issueTypeVideo get() = localized("Video", "Видео")
    val issueTypeScreenshot get() = localized("Screenshot", "Скриншот")

    fun annotationsTitle(count: Int): String =
        localized("Annotations ($count)", "Аннотации ($count)")

    fun downloadingFile(fileName: String): String =
        localized("Downloading $fileName…", "Скачивание $fileName…")

    fun recordingFailed(message: String): String =
        localized("Recording failed: $message", "Ошибка записи: $message")

    fun markMoments(current: Int, max: Int): String =
        localized("Mark key moments ($current/$max)", "Отметьте ключевые моменты ($current/$max)")

    fun connectingViaRelay(relayHost: String): String =
        localized("Connecting via relay $relayHost…", "Подключение через relay $relayHost…")

    fun connectingToHost(host: String, port: Int): String =
        localized("Connecting to $host:$port", "Подключение к $host:$port")
}

/** Whether the overlay should speak Russian, as resolved by each platform's locale rules. */
internal expect val isRussianLocale: Boolean
