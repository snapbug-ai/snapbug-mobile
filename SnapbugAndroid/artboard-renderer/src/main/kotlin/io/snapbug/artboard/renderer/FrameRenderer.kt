package io.snapbug.artboard.renderer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import java.lang.reflect.Method
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Что рисовать: один вариант превью (локаль × тема). */
data class FrameRequest(
    val method: Method,
    val isScreen: Boolean,
    val widthDp: Int,
    val heightDp: Int,
    val isDark: Boolean,
    val localeTag: String?,
    val background: Long?,
    /** Значения параметров превью до `Composer` — одно значение `@PreviewParameter` или ничего. */
    val arguments: List<Any?> = emptyList(),
)

/** Результат: PNG и размер кадра в dp (у компонента — по содержимому). */
class RenderedFrame(val png: ByteArray, val widthDp: Int, val heightDp: Int)

/**
 * Рисует превью в PNG через [ImageComposeScene]: Skia без окна, без эмулятора и без Robolectric.
 * Сцена не потокобезопасна, поэтому кадры рисуются строго по одному.
 */
class FrameRenderer(private val scale: Float) : FrameBackend {

    override fun render(request: FrameRequest): RenderedFrame = withLocale(request.localeTag) { runBlocking { renderHere(request) } }

    /**
     * Всё на одном потоке: сцена получает event loop `runBlocking`, поэтому корутины превью
     * (`LaunchedEffect`, `withContext(Dispatchers.Default)`) возвращаются сюда, а не продолжают
     * композицию на потоках пула — Compose такого не допускает. Ошибка в корутине превью отменяет
     * `runBlocking` и делает кадр упавшим, а не теряется в чужом потоке.
     */
    private suspend fun kotlinx.coroutines.CoroutineScope.renderHere(request: FrameRequest): RenderedFrame {
        val widthPx = (request.widthDp * scale).roundToInt().coerceAtLeast(1)
        val heightPx = (request.heightDp * scale).roundToInt().coerceAtLeast(1)
        // Сцена создаётся пустой и наполняется потом: превью, упавшее при композиции,
        // всё равно освобождает Skia-поверхность в finally.
        // Своя Job под корутины сцены: после close() они отменяются явно, иначе бесконечный цикл
        // превью (ожидание кадров, анимация) держал бы runBlocking до таймаута.
        val sceneJob = Job(coroutineContext[Job])
        val scene = ImageComposeScene(
            width = widthPx,
            height = heightPx,
            density = Density(scale),
            coroutineContext = coroutineContext + sceneJob,
        )
        return try {
            var measured: IntSize? = null
            val backdrop = request.background?.let { Color(it) }
                ?: if (request.isDark) DARK_BACKDROP else LIGHT_BACKDROP
            scene.setContent {
                PreviewEnvironment(isDark = request.isDark) {
                    if (request.isScreen) {
                        Box(Modifier.fillMaxSize().background(backdrop)) { InvokePreview(request.method, request.arguments) }
                    } else {
                        Box(
                            Modifier
                                .wrapContentSize(Alignment.TopStart)
                                .onSizeChanged { measured = it }
                                .background(backdrop),
                        ) { InvokePreview(request.method, request.arguments) }
                    }
                }
            }
            // Загрузка ресурсов и LaunchedEffect не заканчиваются за один кадр, а между прыжками корутины
            // на другой поток сцена ненадолго затихает. Кадр готов, когда сцена спокойна несколько кадров
            // подряд и прошло не меньше минимума. Бесконечная анимация или тяжёлый шейдер на CPU-растре
            // не дают затихнуть — их ограничивает бюджет.
            var time = 0L
            var quiet = 0
            val start = System.nanoTime()
            while (true) {
                time += FRAME_NANOS
                scene.render(time)
                // Дать корутинам превью отработать между кадрами, не крутя цикл вхолостую.
                delay(PAUSE_MILLIS)
                quiet = if (scene.hasInvalidations()) 0 else quiet + 1
                val elapsed = System.nanoTime() - start
                if (quiet >= QUIET_FRAMES && elapsed >= MIN_SETTLE_NANOS) break
                if (elapsed >= SETTLE_BUDGET_NANOS) break
            }
            val image = scene.render(time + FRAME_NANOS).awt()

            val size = measured
            if (request.isScreen || size == null || size.width <= 0 || size.height <= 0) {
                RenderedFrame(image.png(), request.widthDp, request.heightDp)
            } else {
                val w = size.width.coerceAtMost(widthPx)
                val h = size.height.coerceAtMost(heightPx)
                RenderedFrame(image.getSubimage(0, 0, w, h).png(), (w / scale).roundToInt(), (h / scale).roundToInt())
            }
        } finally {
            scene.close()
            sceneJob.cancel()
        }
    }

    /**
     * PNG через AWT, а не через Skia: рендер работает со Skia клиента, а сигнатуры её кодировщика
     * менялись (`Image.encodeToData` в skiko 0.144 и 0.150 бинарно несовместимы). Переход в AWT —
     * публичный API Compose Desktop, он стабилен.
     */
    private fun Image.awt(): BufferedImage = toComposeImageBitmap().toAwtImage()

    private fun BufferedImage.png(): ByteArray =
        ByteArrayOutputStream().also { check(ImageIO.write(this, "png", it)) { "ImageIO не записал PNG" } }.toByteArray()

    private companion object {
        const val FRAME_NANOS = 16_000_000L
        const val QUIET_FRAMES = 5
        const val PAUSE_MILLIS = 2L
        const val MIN_SETTLE_NANOS = 300_000_000L
        const val SETTLE_BUDGET_NANOS = 3_000_000_000L
        val LIGHT_BACKDROP = Color(0xFFFFFFFF)
        val DARK_BACKDROP = Color(0xFF121212)
    }
}

/**
 * Локаль на всё время жизни сцены. Ресурсы Compose Multiplatform берут язык из
 * `Locale.getDefault()` при каждом обращении и грузятся асинхронно, поэтому подменять локаль
 * только на время композиции мало. Умолчание процесса восстанавливается всегда.
 */
internal fun <T> withLocale(tag: String?, block: () -> T): T {
    val locale = tag?.replace('_', '-')?.takeIf(String::isNotBlank)?.let(Locale::forLanguageTag) ?: return block()
    val previous = Locale.getDefault()
    Locale.setDefault(locale)
    return try {
        block()
    } finally {
        Locale.setDefault(previous)
    }
}
