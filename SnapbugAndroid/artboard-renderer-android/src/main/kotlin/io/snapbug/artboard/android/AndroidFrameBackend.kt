package io.snapbug.artboard.android

import android.content.ComponentName
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.currentComposer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runAndroidComposeUiTest
import androidx.test.espresso.IdlingPolicies
import io.snapbug.artboard.renderer.FrameBackend
import io.snapbug.artboard.renderer.FrameRequest
import io.snapbug.artboard.renderer.RenderedFrame
import io.snapbug.artboard.renderer.invokePreview
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Рисует превью в настоящей Android-разметке под Robolectric: ресурсы, тема и шрифты — модуля
 * клиента, конфигурация (размер, плотность, тема, язык) — через квалификаторы Robolectric.
 *
 * Время Compose стоит, и кадр снимается после [SETTLE_MILLIS] виртуального времени: бесконечная
 * анимация (спиннер, шиммер) иначе не даёт кадру устояться никогда. Мигающий курсор не даёт Compose
 * затихнуть — ожидание тишины ограничено [IDLE_TIMEOUT_SECONDS], после чего кадр всё равно снимается.
 */
@OptIn(ExperimentalTestApi::class)
class AndroidFrameBackend(
    private val scale: Float,
    private val screenWidthDp: Int,
    private val screenHeightDp: Int,
) : FrameBackend {
    init {
        IdlingPolicies.setMasterPolicyTimeout(IDLE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        IdlingPolicies.setIdlingResourceTimeout(IDLE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        // Активити для превью — без ui-test-manifest в манифесте приложения клиента. Тема своя, без
        // ActionBar: тема приложения клиента дала бы шапку с именем класса поверх каждого кадра.
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager)
            .addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
            .theme = android.R.style.Theme_Material_Light_NoActionBar
    }

    override fun render(request: FrameRequest): RenderedFrame {
        val first = capture(request)
        // Диалог или нижний лист — своё окно поверх экрана: такое превью снимается экраном,
        // иначе холст компонента (до 1200 dp) вышел бы почти пустым.
        if (first.windows > 1 && !request.isScreen) {
            return capture(request.copy(isScreen = true, widthDp = screenWidthDp, heightDp = screenHeightDp)).frame
        }
        return first.frame
    }

    private class Capture(val frame: RenderedFrame, val windows: Int)

    private fun capture(request: FrameRequest): Capture {
        RuntimeEnvironment.setQualifiers(qualifiers(request))
        var bounds: android.graphics.Rect? = null
        var shot: WindowShot? = null
        runAndroidComposeUiTest(ComponentActivity::class.java) {
            mainClock.autoAdvance = false
            settle {
                setContent {
                    CompositionLocalProvider(LocalInspectionMode provides true) {
                        val backdrop = Color(request.background ?: if (request.isDark) DARK_BACKDROP else LIGHT_BACKDROP)
                        val size = if (request.isScreen) Modifier.fillMaxSize() else Modifier.wrapContentSize(Alignment.TopStart)
                        Box(
                            size
                                .onGloballyPositioned { coordinates ->
                                    val r = coordinates.boundsInWindow()
                                    bounds = android.graphics.Rect(
                                        r.left.roundToInt(), r.top.roundToInt(), r.right.roundToInt(), r.bottom.roundToInt(),
                                    )
                                }
                                .background(backdrop),
                        ) {
                            invokePreview(request.method, request.arguments, currentComposer)
                        }
                    }
                }
                mainClock.advanceTimeBy(SETTLE_MILLIS)
            }
            shot = WindowCapture.capture()
        }
        val windowShot = checkNotNull(shot) { "окна превью не сняты" }
        val image = windowShot.bitmap
        val area = bounds
        val cropped = if (request.isScreen || windowShot.windows > 1 || area == null || area.isEmpty) {
            image
        } else {
            val w = area.width().coerceAtMost(image.width - area.left)
            val h = area.height().coerceAtMost(image.height - area.top)
            Bitmap.createBitmap(image, area.left, area.top, w, h)
        }
        val png = ByteArrayOutputStream().also { out ->
            check(cropped.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG не записался" }
        }.toByteArray()
        return Capture(
            RenderedFrame(png, (cropped.width / scale).roundToInt(), (cropped.height / scale).roundToInt()),
            windowShot.windows,
        )
    }

    /**
     * Квалификаторы конфигурации: язык, размер экрана в dp, тема, плотность. Строка задаёт
     * конфигурацию целиком, поэтому прошлое превью на следующее не влияет.
     */
    private fun qualifiers(request: FrameRequest): String = buildList {
        request.localeTag?.replace('_', '-')?.takeIf(String::isNotBlank)?.let { add("b+" + it.replace('-', '+')) }
        add("w${request.widthDp}dp")
        add("h${request.heightDp}dp")
        add(if (request.isDark) "night" else "notnight")
        add("${(scale * 160).roundToInt()}dpi")
    }.joinToString("-")

    private companion object {
        const val SETTLE_MILLIS = 1_000L
        const val IDLE_TIMEOUT_SECONDS = 3L
        const val LIGHT_BACKDROP = 0xFFFFFFFF
        const val DARK_BACKDROP = 0xFF121212
    }
}

/**
 * Compose не затих за отведённое время (мигающий курсор, бесконечный цикл ожидания) — это не
 * ошибка превью: разметка готова, кадр снимается как есть. Остальные исключения — причина падения кадра.
 */
private inline fun settle(block: () -> Unit) {
    try {
        block()
    } catch (e: Throwable) {
        if (!e.isNotIdle()) throw e
    }
}

private fun Throwable.isNotIdle(): Boolean =
    generateSequence(this) { it.cause?.takeIf { cause -> cause !== it } }.any { "NotIdle" in it.javaClass.simpleName }
