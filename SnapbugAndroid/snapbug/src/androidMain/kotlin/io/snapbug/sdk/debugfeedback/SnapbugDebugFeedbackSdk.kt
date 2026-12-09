package io.snapbug.sdk.debugfeedback

import io.snapbug.sdk.R
import io.snapbug.annotation.ReportSheetTheme
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import io.snapbug.sdk.debugfeedback.consent.ConsentPolicyBridge
import io.snapbug.sdk.debugfeedback.internal.DebugFeedbackOverlayImpl
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.overlay.FloatingBubbleService
import io.snapbug.sdk.debugfeedback.overlay.SnapbugOwnUi
import io.snapbug.sdk.debugfeedback.overlay.OverlayPermissionHelper
import io.snapbug.sdk.debugfeedback.overlay.bubbleShownWhenIdle
import io.snapbug.sdk.debugfeedback.overlay.overlayPermissionNeededAtStart
import io.snapbug.sdk.debugfeedback.overlay.pendingEntryFresh
import io.snapbug.sdk.debugfeedback.video.RecorderActivity
import io.snapbug.sdk.debugfeedback.platform.initFileSystem
import io.snapbug.sdk.debugfeedback.recorder.TimelineRecorder
import io.snapbug.sdk.debugfeedback.recorder.TimelineStore
import io.snapbug.sdk.debugfeedback.reports.ReportsRuntime
import io.snapbug.sdk.debugfeedback.shake.ShakeController
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Public entry point for the Snapbug Debug Feedback SDK.
 *
 * Wiring:
 * ```
 * // MainActivity.onCreate
 * SnapbugDebugFeedbackSdk.init(this, DebugFeedbackConfig(enabled = BuildConfig.DEBUG))
 *
 * // Root @Composable
 * SnapbugDebugFeedbackSdk.Overlay()
 * ```
 */
object SnapbugDebugFeedbackSdk {

    private val configRef = AtomicReference(DebugFeedbackConfig(enabled = false))
    private val activityRef = AtomicReference<WeakReference<Activity>?>(null)
    /** Последний экран хоста (не [SnapbugOwnUi]) — его снимает пузырь, см. [captureTarget]. */
    private val hostActivityRef = AtomicReference<WeakReference<Activity>?>(null)
    private val appContextRef = AtomicReference<Context?>(null)
    private val recorderRef = AtomicReference<TimelineRecorder?>(null)
    private val overlayPending = AtomicBoolean(false)
    private val hostForeground = AtomicBoolean(false)
    private val shortcutRegistered = AtomicBoolean(false)

    /**
     * Пользователь сам убрал оверлей («Close» в меню пузыря или «Exit» в уведомлении),
     * и за эту жизнь процесса его никто явно не вернул. Автоматический старт из
     * `Snapbug.start()` ([startOverlayUnlessDismissed]) такое решение уважает; явные
     * пути — шейк, ярлык на иконке, прямой вызов [startOverlay] хостом — снимают флаг.
     */
    private val overlayClosedByUser = AtomicBoolean(false)
    private var lifecycleCallbackRegistered = false
    private val shake = ShakeController()

    /**
     * Что сделать, когда экран хоста резюмнется: точку входа без хоста спереди (действие
     * уведомления, ярлык на иконке, в т. ч. холодный старт) [SnapbugShortcutActivity] сначала
     * выводит хост вперёд, а снимок/запись — уже с ним на экране.
     */
    private val pendingEntry = AtomicReference<PendingEntry?>(null)

    /**
     * Запись остановлена без экрана (лимит длительности, пока приложение в фоне и без «поверх
     * окон» — экран оттуда не открыть): шторка с видео откроется на следующем резюме хоста.
     */
    private val videoSheetPending = AtomicBoolean(false)

    /**
     * Разрешение «поверх окон» автостарт уже спрашивал в этом процессе. `Snapbug.start()`
     * повторяется на каждом `onCreate` (поворот тоже) — отказ не должен открывать экран
     * настроек снова и снова. Явные пути (хост зовёт [startOverlay], тоггл шейка) спрашивают.
     */
    private val overlayPermissionAsked = AtomicBoolean(false)

    /**
     * Keep the floating bubble on screen the whole time (`true`), or show it only while a screen
     * recording runs (`false`, the default since SNA-271). In the default mode a shake, the
     * notification's actions and the app-icon shortcut open the report sheet directly; the
     * bubble appears red with a timer while recording (tap — stop) and goes away afterwards.
     * When shake cannot open the report the bubble stays on screen anyway ([bubbleShownAtRest]).
     * Set before [startOverlay]; `Snapbug.start { debugFeedback { alwaysShowBubble = … } }` sets it.
     */
    var alwaysShowBubble: Boolean = false

    /**
     * Colors of the report sheet (SNA-272): [ReportSheetTheme.Dark] (graphite), [ReportSheetTheme.Light],
     * [ReportSheetTheme.System] or [ReportSheetTheme.fromAccent]. `null` (default) — the app's
     * `<meta-data>` `ai.snapbug.SHEET_THEME` (`dark` / `light` / `system`) and `ai.snapbug.ACCENT`
     * (`#RRGGBB`), else graphite. Read each time a sheet opens; the accent also tints the editor.
     * `Snapbug.start { debugFeedback { sheetTheme = … } }` sets it.
     */
    var sheetTheme: ReportSheetTheme? = null

    /** Не из кода — из `<meta-data>` хоста; читается один раз на процесс. */
    @Volatile private var metaSheetTheme: Result<ReportSheetTheme?>? = null

    /** Тема шторки: явная [sheetTheme], иначе `<meta-data>` хоста, иначе графит. */
    internal fun resolvedSheetTheme(context: Context): ReportSheetTheme {
        sheetTheme?.let { return it }
        val meta = metaSheetTheme ?: runCatching {
            val bundle = context.packageManager
                .getApplicationInfo(context.packageName, android.content.pm.PackageManager.GET_META_DATA)
                .metaData
            @Suppress("DEPRECATION")
            ReportSheetTheme.fromSettings(bundle?.get(META_SHEET_THEME), bundle?.get(META_ACCENT))
        }.also { metaSheetTheme = it }
        return meta.getOrNull() ?: ReportSheetTheme.Dark
    }

    private const val META_SHEET_THEME = "ai.snapbug.SHEET_THEME"
    private const val META_ACCENT = "ai.snapbug.ACCENT"

    /**
     * Пузырь на экране и без записи: [alwaysShowBubble] — или шейк не может открыть отчёт
     * (хост выключил шейк, человек выключил тоггл в шторке, нет акселерометра). Без шейка пузырь —
     * единственный надёжный вход ([bubbleShownWhenIdle]). Читается при каждом решении о
     * видимости, так что тоггл шейка в шторке действует сразу (пузырь появляется, когда она
     * закроется).
     */
    internal fun bubbleShownAtRest(): Boolean =
        bubbleShownWhenIdle(alwaysShowBubble, shakeCanOpenReport = shake.canRaiseOverlay())

    /** Initialises the SDK. Call as early as possible in `Activity.onCreate`. */
    fun init(activity: Activity, config: DebugFeedbackConfig = DebugFeedbackConfig()) {
        // Первым: каталог отчётов (reportStoreDir) берётся из этого контекста.
        initFileSystem(activity.applicationContext)
        // Хранилище и очередь пакетов — одни на процесс; повторный init их не пересоздаёт.
        if (config.enabled) {
            ReportsRuntime.start(config)
            // Прогон по отчёту ждёт решения — уведомление ведёт в карточку задачи (SNA-228).
            io.snapbug.sdk.debugfeedback.flow.DecisionNotifier.start(activity)
        }
        configRef.set(config)
        activityRef.set(WeakReference(activity))
        if (activity !is SnapbugOwnUi) hostActivityRef.set(WeakReference(activity))
        appContextRef.set(activity.applicationContext)
        // Registered here rather than only on the overlay-permission path: the
        // callbacks keep activityRef pointing at whatever is actually on screen
        // (init() alone pins it to the launch Activity forever) and track whether
        // the host app is foreground at all, which the screenshot path needs.
        registerLifecycleCallbackIfNeeded(activity)
        // Seed the flag: a host that calls start() from an already-resumed
        // Activity gets no onActivityResumed until it navigates, and would
        // otherwise look backgrounded to the screenshot path.
        if (activity is LifecycleOwner) {
            hostForeground.set(activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        }

        // Detach any previous recorder (re-init / rotation).
        recorderRef.getAndSet(null)?.detach()

        // Best-effort, idempotent: subscribes to the plugin's policy updates so
        // a `ToDevice.policy` response is decoded and cached as soon as it
        // arrives, ahead of the next report being built.
        ConsentPolicyBridge.attach()

        if (config.enabled && config.collectTimeline) {
            TimelineStore.configure(
                maxEvents = config.timelineMaxEvents,
                maxAgeSeconds = config.timelineMaxAgeSeconds,
                screenNameProvider = config.screenNameProvider,
            )
            val recorder = TimelineRecorder()
            recorder.attach(activity)
            recorderRef.set(recorder)
        } else {
            TimelineStore.shutdown()
        }

        // Колбэк уже приходит с main Looper (registerListener без Handler),
        // но runOnUiThread в openReport() оставлен как страховка на случай, если это
        // когда-нибудь изменится, и не стоит ничего, если поток уже main.
        shake.configure(config) { openReport() }
        if (hostForeground.get()) shake.onHostForeground()
    }

    /**
     * Replace the current config at runtime (e.g. to disable the overlay).
     *
     * The `OverlayMode` gate that forces `shakeToOpen = false` for `FAB`/`NONE` hosts lives
     * in the caller (`snapbug-all`'s `Snapbug.Companion.start()`), not in this type or in
     * [DebugFeedbackConfig] itself — this module has no `OverlayMode` dependency. A host
     * that started with `OverlayMode.NONE` and later calls `updateConfig(DebugFeedbackConfig())`
     * (or any config with `shakeToOpen = true`) re-arms shake directly, bypassing that gate
     * and getting back the overlay-raising behaviour it removed.
     */
    fun updateConfig(config: DebugFeedbackConfig) {
        configRef.set(config)
        // Хозяин мог начать с выключенным SDK и включить его только здесь.
        if (config.enabled) ReportsRuntime.start(config)
        shake.configure(config) { openReport() }
    }

    internal fun currentConfig(): DebugFeedbackConfig = configRef.get()
    internal fun currentActivity(): Activity? = activityRef.get()?.get()

    /**
     * Что снимать по тапу пузыря: текущий экран, а если это экран Snapbug (из «Задач» ушли на
     * рабочий стол — пузырь снова виден, а последним резюмился наш экран) — последний экран
     * хоста. Иначе снимок поднимал и ловил наш же UI вместо приложения.
     */
    internal fun captureTarget(): Activity? =
        currentActivity()?.takeIf { it !is SnapbugOwnUi } ?: hostActivityRef.get()?.get()

    /** Свой экран Snapbug сейчас резюмнут (спереди) — пузырь в это время не показывают. */
    internal fun isOwnUiInFront(): Boolean = hostForeground.get() && currentActivity() is SnapbugOwnUi

    /**
     * Opens the bug-report flow (screenshot → report sheet → send) — exactly what the shake
     * gesture does. No-op before [init] (no current Activity yet).
     */
    fun openReport() {
        val target = currentActivity() ?: return
        // Свой экран Snapbug спереди (шторка, Задачи, Спросить AI…): снимок поймал бы наш
        // же UI, а не приложение. Шейк здесь ничего не делает — отчёт уже открыт или рядом.
        if (target is SnapbugOwnUi) return
        // Во время записи шейк ничего не делает: шторка закрыла бы пузырь-«Стоп» и попала бы в видео.
        if (FloatingBubbleService.isCapturing()) return
        target.runOnUiThread { raiseOverlayAndOpenReport(target) }
    }

    /** Whether the host app's Activity is currently resumed (i.e. its window can be captured). */
    internal fun isHostForeground(): Boolean = hostForeground.get()
    internal fun currentAppContext(): Context? = appContextRef.get()
    internal fun shakeController(): ShakeController = shake

    /**
     * Поднимет ли встряхивание пузырь: шейк разрешён конфигом, тоггл пользователя включён,
     * акселерометр есть. `Snapbug.start()` по нему решает, показывать ли пузырь сразу.
     * До [init] — `false`.
     */
    fun canShakeRaiseOverlay(): Boolean = shake.canRaiseOverlay()

    /**
     * Поднимает оверлей и сразу открывает отчёт: снимок экрана → шторка (до SNA-268 —
     * меню пузыря). Единая точка для home-screen shortcut, кнопок уведомления и шейка.
     *
     * Разрешение «поверх окон» здесь не спрашивается: без него сервис всё равно стартует, а
     * шторка открывается (не рисуется лишь пузырь). Раньше при `alwaysShowBubble` и отказе каждый
     * шейк и ярлык снова уводили на экран разрешения, и отчёт не открывался вовсе.
     */
    internal fun raiseOverlayAndOpenReport(activity: Activity) {
        if (startOverlayService(activity)) {
            FloatingBubbleService.openReport(activity)
        }
    }

    /** Starts the overlay service: the notification with its actions, recording, and — when it
     *  is shown at rest ([alwaysShowBubble], or shake cannot open the report) — the floating bubble.
     *
     *  An explicit request: it also clears a previous "closed by the user" state, so the
     *  overlay comes back even if the user dismissed it earlier in this process. Hosts that
     *  start the overlay automatically on every launch should use
     *  [startOverlayUnlessDismissed] instead.
     *
     *  The service starts even without SYSTEM_ALERT_WINDOW — shake, the notification and the
     *  shortcut keep working; only the bubble waits for the permission, which this call asks for
     *  when the bubble should be on screen.
     *
     *  @return true if the service was started (feedback enabled); false if feedback is disabled. */
    fun startOverlay(activity: Activity): Boolean = startOverlay(activity, askPermission = true)

    private fun startOverlay(activity: Activity, askPermission: Boolean): Boolean {
        if (!startOverlayService(activity)) return false
        if (askPermission) askOverlayPermissionIfBubbleNeedsIt(activity)
        return true
    }

    /** Сервис оверлея — всегда, разрешение «поверх окон» ему не нужно (SNA-271, ревью). */
    private fun startOverlayService(activity: Activity): Boolean {
        if (!currentConfig().enabled) return false
        overlayClosedByUser.set(false)
        FloatingBubbleService.start(activity)
        return true
    }

    /**
     * Пузырь должен быть на экране в покое ([overlayPermissionNeededAtStart]), а рисовать его
     * нельзя — экран разрешения; вернувшись с ним, хост резюмится и сервис дорисует пузырь.
     */
    private fun askOverlayPermissionIfBubbleNeedsIt(activity: Activity) {
        val needed = overlayPermissionNeededAtStart(alwaysShowBubble, shakeCanOpenReport = shake.canRaiseOverlay())
        if (!needed || OverlayPermissionHelper.canDrawOverlays(activity)) return
        overlayPermissionAsked.set(true)
        overlayPending.set(true)
        registerLifecycleCallbackIfNeeded(activity)
        OverlayPermissionHelper.requestOverlayPermission(activity)
    }

    /**
     * Человек переключил шейк в шторке. Выключил, а других входов может не быть — пузырь
     * становится постоянным ([bubbleShownWhenIdle]); нет разрешения «поверх окон» — спросить
     * его сейчас, пока человек сам меняет способ вызова. Видимость сервис пересчитает, когда
     * шторка уйдёт с экрана (пока она спереди, пузыря нет в любом режиме).
     */
    internal fun onShakeToggleChanged(activity: Activity) {
        if (!currentConfig().enabled) return
        askOverlayPermissionIfBubbleNeedsIt(activity)
    }

    /**
     * Starts the overlay unless the user has closed it in this process.
     *
     * For the automatic start on launch (`Snapbug.start()` from `Activity.onCreate`). That
     * call repeats on every Activity recreation — a screen rotation included — and with
     * plain [startOverlay] a bubble the user had just closed came back from a single turn
     * of the phone. Closing keeps the overlay down until an explicit way back: a shake,
     * the home-screen shortcut, or the host calling [startOverlay].
     *
     * @return what [startOverlay] returns, or false when skipped because of the user's close.
     */
    fun startOverlayUnlessDismissed(activity: Activity): Boolean {
        if (overlayClosedByUser.get()) return false
        if (activity is SnapbugOwnUi) return false
        // Разрешение — один раз за процесс: этот путь повторяется на каждом onCreate.
        return startOverlay(activity, askPermission = !overlayPermissionAsked.get())
    }

    /** Что точка входа без хоста спереди ([SnapbugShortcutActivity]) делает с хостом на экране. */
    internal enum class EntryAction { REPORT, RECORD }

    /** Отложенная точка входа и когда её нажали ([SystemClock.elapsedRealtime]). */
    private class PendingEntry(val action: EntryAction, val createdAtMs: Long)

    /**
     * Ярлык на иконке и кнопки уведомления (SNA-271 — по умолчанию пузыря нет, это и есть способ
     * без шейка): вывести экран хоста вперёд и, когда он резюмнется, снять его → шторка
     * ([EntryAction.REPORT]) или начать запись ([EntryAction.RECORD]). [entry] — сам экран-трамплин:
     * открывать экраны можно только из него (из сервиса, запущенного уведомлением, Android 12+
     * без разрешения «поверх окон» не даёт). Процесс мог быть холодным (SDK ещё не
     * инициализирован) — тогда запускается главный экран приложения, а действие ждёт его.
     */
    internal fun openFromEntryPoint(entry: Activity, action: EntryAction) {
        // Как лаунчер: интент главного экрана с NEW_TASK выводит вперёд живую задачу хоста как
        // есть (сверху — экран, где был человек), а холодный процесс — запускает. Экран хоста
        // с REORDER_TO_FRONT из чужой задачи (трамплин — в своей) на Android 10 создавал второй
        // экземпляр поверх первого.
        // Без `package`: лаунчер его не ставит, а корневой интент задачи сравнивается целиком
        // (filterEquals) — с пакетом он «другой», и система опять создавала второй экземпляр.
        val launch = entry.packageManager.getLaunchIntentForPackage(entry.packageName)
            ?.setPackage(null)
            ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val host = hostActivityRef.get()?.get()?.takeUnless { it.isFinishing || it.isDestroyed }
        val intent = launch
            ?: host?.let { Intent(entry, it.javaClass).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NEW_TASK) }
            ?: return
        pendingEntry.set(PendingEntry(action, SystemClock.elapsedRealtime()))
        runCatching { entry.startActivity(intent) }.onFailure { pendingEntry.set(null) }
    }

    /**
     * «Записать» из уведомления. Разрешение «поверх окон» не требуется (в отличие от «Записать
     * видео» в шторке): человек пришёл из уведомления, и «Стоп» там же — это экран
     * ([RecorderActivity.stopIntent]), который система открывает по нажатию и с приложением в
     * фоне. С разрешением запись ведёт ещё и красный пузырь.
     */
    private fun runEntry(host: Activity, action: EntryAction) {
        if (host.isFinishing || host.isDestroyed) return
        when (action) {
            EntryAction.REPORT -> raiseOverlayAndOpenReport(host)
            EntryAction.RECORD -> if (startOverlayService(host)) FloatingBubbleService.startRecording(host)
        }
    }

    /** См. [videoSheetPending]: зовёт стратегия записи, когда стоп пришёлся на приложение в фоне. */
    internal fun showVideoSheetOnNextResume() {
        videoSheetPending.set(true)
    }

    /** Пользователь убрал оверлей сам: см. [overlayClosedByUser]. */
    internal fun onOverlayClosedByUser() {
        overlayClosedByUser.set(true)
    }

    private fun registerLifecycleCallbackIfNeeded(activity: Activity) {
        if (lifecycleCallbackRegistered) return
        lifecycleCallbackRegistered = true
        activity.application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(act: Activity) {
                    activityRef.set(WeakReference(act))
                    if (act !is SnapbugOwnUi) hostActivityRef.set(WeakReference(act))
                    hostForeground.set(true)
                    if (act !is SnapbugOwnUi) {
                        if (videoSheetPending.getAndSet(false)) {
                            // Запись уже остановлена — экран стопа сразу покажет шторку с видео.
                            runCatching { act.startActivity(RecorderActivity.stopIntent(act)) }
                        } else {
                            pendingEntry.getAndSet(null)
                                // Нажали давно, а хост резюмнулся только сейчас — это уже не тот жест.
                                ?.takeIf { pendingEntryFresh(it.createdAtMs, SystemClock.elapsedRealtime()) }
                                ?.let { entry ->
                                    // Первый кадр хоста ещё не нарисован: снимок ждёт его.
                                    act.window.decorView.postDelayed({ runEntry(act, entry.action) }, ENTRY_SETTLE_MS)
                                }
                        }
                    }
                    if (overlayPending.get() && OverlayPermissionHelper.canDrawOverlays(act)) {
                        overlayPending.set(false)
                        FloatingBubbleService.start(act)
                    }
                    shake.onHostForeground()
                }

                override fun onActivityCreated(a: Activity, s: Bundle?) = Unit
                override fun onActivityStarted(a: Activity) = Unit

                // Cleared only for the Activity we currently believe is on screen:
                // during A → B navigation B resumes before A pauses, and an
                // unconditional clear here would mark a foreground app as background.
                override fun onActivityPaused(a: Activity) {
                    if (activityRef.get()?.get() === a) {
                        hostForeground.set(false)
                        // Пересоздание Activity (поворот, смена размера окна) — не уход
                        // в фон: новая Activity резюмится следом. Остановка монитора
                        // сбросила бы набранные пики, а поворот — обычное следствие
                        // самой тряски в приложении с автоповоротом. Флаг для
                        // скриншота выше при этом честно снят: окна сейчас нет.
                        if (!a.isChangingConfigurations) shake.onHostBackground()
                    }
                }

                override fun onActivityStopped(a: Activity) = Unit
                override fun onActivitySaveInstanceState(a: Activity, s: Bundle) = Unit
                override fun onActivityDestroyed(a: Activity) = Unit
            },
        )
    }

    /** Stops the floating bubble overlay service if running. */
    fun stopOverlay(context: Context) {
        FloatingBubbleService.stop(context)
    }

    /**
     * Registers a dynamic Home Screen shortcut ("Snapbug") that opens the report sheet on
     * long-press of the app icon. Appended alongside any shortcuts the host app registers.
     * Safe no-op below API 25. Call after [startOverlay].
     */
    fun registerHomeScreenShortcut(activity: Activity) {
        val intent = Intent(activity, SnapbugShortcutActivity::class.java).apply {
            action = Intent.ACTION_VIEW
        }
        val shortcut = ShortcutInfoCompat.Builder(activity, "snapbug_open_menu")
            .setShortLabel("Snapbug")
            .setLongLabel(Strings.shortcutLongLabel)
            .setIcon(IconCompat.createWithResource(activity, R.drawable.snapbug_ic_shortcut))
            .setIntent(intent)
            .build()
        ShortcutManagerCompat.pushDynamicShortcut(activity, shortcut)
        shortcutRegistered.set(true)
    }

    /**
     * Действительно ли за это время процесса был зарегистрирован home-screen
     * shortcut — а не просто "мог бы быть". [registerHomeScreenShortcut] вызывается
     * только слоем `snapbug-all` (только для режима оверлея BUBBLE и когда хост его
     * не выключил), а RecorderApp не вызывает его вовсе — отсюда этот флаг нужен,
     * чтобы close-подсказка не обещала долгое нажатие на иконку, которое ни к чему
     * не приведёт.
     */
    internal fun hasRegisteredHomeScreenShortcut(): Boolean = shortcutRegistered.get()

    /**
     * Renders the floating action button and feedback modal. No-op if the
     * SDK has not been initialised or [DebugFeedbackConfig.enabled] is
     * `false`.
     */
    @Composable
    fun Overlay() {
        DebugFeedbackOverlayImpl()
    }

    /** Пауза после резюма хоста перед снимком из точки входа: первый кадр должен успеть лечь. */
    private const val ENTRY_SETTLE_MS = 350L
}
