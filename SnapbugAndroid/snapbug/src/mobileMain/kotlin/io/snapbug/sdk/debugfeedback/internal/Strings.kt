package io.snapbug.sdk.debugfeedback.internal

/**
 * Localized strings for the debug-feedback SDK overlay.
 *
 * The en/ru table lives here rather than in the platform actuals so translations can't drift
 * between platforms. Only locale detection is platform-specific.
 */
internal object Strings {
    /**
     * Test seam: forces the Russian column regardless of the platform locale. Without it a host
     * test only ever sees English, so a string that stays English on a Russian device is
     * unobservable. `null` (the default) defers to the platform.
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

    val send get() = localized("Send", "Отправить")
    val autopilot get() = localized("Auto-approve plan", "Принимать план сам")
    val runOptions get() = localized("More options", "Доп. настройки")
    val runHow get() = localized("How to fix", "Как чинить")
    val runQuick get() = localized("Quick fix", "Быстро поправить")
    val runVerify get() = localized("Verification", "Проверка")
    val runVerifyDevice get() = localized("On a device", "На устройстве")
    val runVerifyNone get() = localized("Don't verify", "Не проверять")
    fun runVerifyUnavailable(reason: String): String = localized("unavailable · $reason", "недоступно · $reason")
    val runSummaryPlan get() = localized("With a plan", "С планом")
    val runSummaryQuick get() = localized("Quick", "Быстро")
    val runSummaryAutoOn get() = localized("auto-approve", "принимаю сам")
    val runSummaryAutoOff get() = localized("plan for approval", "план на одобрение")
    val runSummaryDevice get() = localized("on a device", "на устройстве")
    val runSummaryNoVerify get() = localized("no verification", "без проверки")
    val runSentDevice get() = localized("verified on a device", "проверка на устройстве")
    val verifyReasonNoDevice get() = localized("no device connected", "нет подключённого устройства")
    val verifyReasonNoBuild get() = localized("no build in project settings", "нет сборки в настройках проекта")
    val verifyReasonNoProject get() = localized("project not found", "проект не определён")
    val verifyReasonIosMac get() = localized("iOS needs a Mac", "iOS — только на Mac")
    val verifyReasonQuick get() = localized("quick fix has no verification", "в быстром режиме проверки нет")
    val verifyReasonIdea get() = localized("ideas aren't verified on a device", "идею не проверяют на устройстве")
    val verifyReasonOther get() = localized("unavailable", "недоступно")
    val reportType get() = localized("Report type", "Тип отчёта")
    val reportTypeAuto get() = localized("Auto", "Авто")
    val reportTypeBug get() = localized("Bug", "Баг")
    val reportTypeIdea get() = localized("Idea", "Идея")
    val decisionNeeded get() = localized("Your decision is needed", "Нужно ваше решение")
    val decisionAnswer get() = localized("Answer", "Ответить")
    fun decisionGate(gate: String): String = when (gate) {
        "gate0" -> localized("The agent has questions about the report", "Агент задал вопросы по отчёту")
        "gate1" -> localized("The agent proposes a fix plan", "Агент предлагает план исправления")
        "gate2" -> localized("The fix is ready — accept the result", "Исправление готово — примите результат")
        "limit" -> localized("Out of attempts — decide what is next", "Попытки кончились — решите, что дальше")
        "command" -> localized("A project command looks broken — apply the manager's fix", "Похоже, сломана команда проекта — примените исправление менеджера")
        else -> localized("The run is waiting for you", "Прогон ждёт вашего ответа")
    }
    val autopilotHint get() = localized(
        "The agent decides the plan, questions and an extra attempt without you",
        "План, вопросы и доп. попытку агент решит без вас",
    )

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
    val videoFileNotFound get() = localized("Video file not found", "Видеофайл не найден")
    val notConnected get() = localized("Snapbug not connected", "Snapbug не подключён")
    val requestingPermissions get() = localized("Requesting permissions...", "Запрос разрешений...")
    val recording get() = localized("\u2B1B Recording...", "\u2B1B Запись...")
    val stop get() = localized("Stop", "Стоп")

    val menuStop get() = localized("Stop", "Стоп")
    val menuRecord get() = localized("Record", "Запись")
    val menuScreenshot get() = localized("Screenshot", "Скриншот")
    val menuVoiceNote get() = localized("Voice note", "Голосовая заметка")

    /** The text is added by the desktop after transcribing the audio. */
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

    // Report sheet: the bubble tap opens it.
    val sheetTitle get() = localized("Report a problem", "Сообщить о проблеме")
    val sheetDescribe get() = localized("What went wrong?", "Что пошло не так?")
    val sheetMarkUp get() = localized("Mark up", "Отметить")
    val sheetVideoMarkUp get() = localized("Key moments", "Моменты")
    val sheetRecordVideo get() = localized("Record video", "Записать видео")
    val sheetVideoAttached get() = localized("Video added", "Видео добавлено")
    val sheetTranscribing get() = localized("Recognising…", "Распознаём…")
    val sheetShake get() = localized("Shake to report", "Встряхнуть, чтобы сообщить")
    val sheetDone get() = localized("Done", "Готово")

    // Shake chooser: shown after a shake, the screenshot is already taken.
    val chooserTitle get() = localized("What do you want to do?", "Что сделать?")
    val chooserScreenshot get() = localized("Screenshot", "Скриншот")
    val chooserVideo get() = localized("Video", "Видео")
    val chooserIssues get() = localized("Issues", "Задачи")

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

    val issuesShareReport get() = localized("Share report", "Поделиться отчётом")

    val issuesShareScreenshot get() = localized("Share screenshot", "Поделиться скриншотом")

    val issuesShareReportConfirmTitle get() = localized("Share the whole report?", "Поделиться всем отчётом?")

    /**
     * Warning before handing the package out. [categories] are the consented data categories,
     * comma-separated and human-readable; `null` means nothing beyond screenshots, video and description.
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

    /** Appended when the report has blur: the original screenshot is in the package too. */
    val issuesShareReportBlurWarning get() = localized(
        "Blur is not applied to the original screenshot in the file — what you hid will be visible.",
        "Размытие в файле не применено к исходному скриншоту — скрытое будет видно.",
    )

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
    val runCommandTitle get() = localized("A project command looks broken", "Похоже, сломана команда проекта")
    val runCommandHint get() = localized(
        "The manager proposed a fix below — apply it on the computer, and the run continues",
        "Менеджер предложил исправление ниже — примените его на компьютере, и прогон продолжится",
    )
    val runAnswerHint get() = localized("Your answer", "Ваш ответ")
    val runCommentHint get() = localized("Comment (needed to send back)", "Комментарий (нужен, чтобы вернуть)")
    val runSendAnswers get() = localized("Answer", "Ответить")
    val runSkip get() = localized("Skip", "Пропустить")
    val runApprove get() = localized("Approve", "Принять")
    val runReject get() = localized("Send back", "Вернуть")
    val runFix get() = localized("Small fix", "Мелкая правка")
    val runStartTitle get() = localized("Fix this report?", "Починить по этому отчёту?")
    val runStartHint get() = localized(
        "The agent on your computer starts a fix run. With Autopilot it accepts the plan itself; you still review the result.",
        "Агент на компьютере начнёт прогон. С автопилотом он сам примет план, приёмка остаётся за вами.",
    )
    val runStart get() = localized("Fix", "Починить")
    val runDismiss get() = localized("Dismiss", "Отклонить")
    val flowNoRepo get() = localized(
        "The app isn't linked to a repository yet. Press Fix once on the computer and pick the folder.",
        "Приложение ещё не привязано к репозиторию. Один раз нажмите «Починить» на компьютере и выберите папку.",
    )
    val runAcceptAsIs get() = localized("Accept as is", "Принять как есть")
    val managerTitle get() = localized("Run manager", "Менеджер прогона")
    val managerHint get() = localized("Ask about the run…", "Спросите о прогоне…")
    val managerApply get() = localized("Apply", "Применить")
    val managerDismiss get() = localized("Dismiss", "Отклонить")
    val managerCommandOnComputer get() = localized("Apply it on the computer", "Применяйте на компьютере")
    val flowDone get() = localized("Done", "Готово")
    val flowStopped get() = localized("Stopped", "Остановлено")
    val flowCancelled get() = localized("Cancelled", "Отменено")
    val flowDismissed get() = localized("Dismissed", "Отклонено")
    val issuesOnDevice get() = localized("On device", "На устройстве")

    val issuesSending get() = localized("Sending…", "Отправляется…")

    val issuesCorrupt get() = localized("Damaged", "Повреждён")

    val issuesUnreadable get() = localized("Unreadable report", "Отчёт не читается")

    val issuesLowSpaceWithPending get() = localized(
        "Low storage: some reports haven't been sent yet",
        "Мало места, есть неотправленные отчёты",
    )

    // Reason for the last failed send, by the desktop's refusal code (see `sendFailureOf`).
    // The raw error text is never shown to the user.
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
    val projectLabel get() = localized("Project", "Проект")
    val projectNotDetermined get() = localized("Not determined", "Не определён")
    val projectChange get() = localized("Change", "Изменить")
    val projectLocked get() = localized(
        "Can't be changed: work on this issue has already started.",
        "Нельзя изменить: работа по задаче уже началась.",
    )
    val projectMoveFailed get() = localized("Couldn't change the project.", "Не удалось сменить проект.")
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
    val reportSectionTitle get() = localized("Report", "Отчёт")
    val a11yExpand get() = localized("Expand", "Развернуть")
    val a11yCollapse get() = localized("Collapse", "Свернуть")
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
        "no-repo" -> flowNoRepo
        else -> code
    }
    val askAiNotConnected get() = localized(
        "Not connected to the desktop. Tap Connect, then try again.",
        "Нет связи с десктопом. Нажмите «Подключить» и повторите.",
    )

    // Audio state on the annotation / feedback screens
    val noAudio get() = localized("No audio", "Без звука")
    val recordingShort get() = localized("Recording…", "Запись…")
    val voiceRecording get() = localized("Recording", "Запись")
    fun audioSize(kilobytes: Long) = localized("Audio: $kilobytes KB", "Аудио: $kilobytes КБ")
    val annotationVoiceHint get() = localized(
        "Speak and draw one mark — then tap Next mark",
        "Говорите и нарисуйте одну отметку — потом «Следующая отметка»",
    )
    /** Clip target: the mark number; ✓ means the mark in the clip is already drawn. */
    fun annotationVoiceTarget(number: Int, claimed: Boolean = false) =
        if (claimed) localized("→ mark $number ✓", "→ отметка $number ✓") else localized("→ mark $number", "→ отметка $number")
    val annotationVoiceNext get() = localized("Next mark", "Следующая отметка")
    fun audioAttached(duration: String) = localized("Audio $duration", "Аудио $duration")

    fun updateAvailable(version: String) =
        localized("Snapbug $version available", "Доступен Snapbug $version")
    val update get() = localized("Update", "Обновить")

    val buildBranch get() = localized("Branch", "Ветка")
    val buildCommit get() = localized("Commit", "Коммит")
    val buildDuration get() = localized("Duration", "Длительность")

    // Foreground-service notifications. These sit in the system shade of the
    // host app, so an English-only one is as visible as any in-app string.
    val bubbleNotificationTitle get() = localized("Snapbug: report a bug", "Snapbug: сообщить об ошибке")
    // No bubble by default: the notification is the way in without a shake.
    val bubbleNotificationText get() = localized("Tap here or shake the phone", "Нажмите сюда или встряхните телефон")
    val recordingNotificationTitle get() = localized("Recording screen", "Запись экрана")
    val recordingNotificationText get() = localized("Tap Stop to finish", "Нажмите «Стоп», чтобы завершить")
    val recordingNotificationChannel get() = localized("Debug Feedback recording", "Запись Debug Feedback")

    val shortcutLongLabel get() = localized("Report a bug", "Сообщить об ошибке")

    // The bubble is drawn only while recording, and that needs "display over other apps".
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

    val issueTypeVideo get() = localized("Video", "Видео")
    val issueTypeScreenshot get() = localized("Screenshot", "Скриншот")

    fun annotationsTitle(count: Int): String =
        localized("Annotations ($count)", "Аннотации ($count)")

    fun downloadingFile(fileName: String): String =
        localized("Downloading $fileName…", "Скачивание $fileName…")

    fun recordingFailed(message: String): String =
        localized("Recording failed: $message", "Ошибка записи: $message")


    fun connectingViaRelay(relayHost: String): String =
        localized("Connecting via relay $relayHost…", "Подключение через relay $relayHost…")

    fun connectingToHost(host: String, port: Int): String =
        localized("Connecting to $host:$port", "Подключение к $host:$port")
}

/** Whether the overlay should speak Russian, as resolved by each platform's locale rules. */
internal expect val isRussianLocale: Boolean
