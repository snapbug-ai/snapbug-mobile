package io.snapbug.artboard.renderer

import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Чем рисуется один кадр. Поиск превью, значения `@PreviewParameter`, id кадров и `frames.json` —
 * общие ([ModuleRenderer]); отличается только отрисовка: на JVM — [FrameRenderer] через
 * `ImageComposeScene`, у Android-модулей — Robolectric (`artboard-renderer-android`).
 */
fun interface FrameBackend {
    fun render(request: FrameRequest): RenderedFrame
}

/**
 * Рисует в отдельном потоке с пределом [timeoutMs]: зависшее превью становится упавшим кадром,
 * а не останавливает весь модуль. Отрисовщик создаётся лениво в этом потоке — модулю без превью
 * классы Compose не нужны вовсе.
 */
class TimedBackend(
    private val timeoutMs: Long,
    private val loader: ClassLoader,
    factory: () -> FrameBackend,
) : FrameBackend, AutoCloseable {
    private val delegate by lazy(factory)
    private var executor: ExecutorService = newExecutor()

    override fun render(request: FrameRequest): RenderedFrame {
        val future = executor.submit<RenderedFrame> { delegate.render(request) }
        try {
            return future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            // Зависший поток не остановить — бросаем его и продолжаем в новом.
            future.cancel(true)
            executor.shutdownNow()
            executor = newExecutor()
            throw IllegalStateException("превью не отрисовалось за $timeoutMs мс")
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        }
    }

    override fun close() {
        executor.shutdownNow()
    }

    private fun newExecutor(): ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "snapbug-artboard-render").apply {
            isDaemon = true
            contextClassLoader = loader
        }
    }
}

/**
 * Вызов composable-функции превью через reflection. После компилятора Compose сигнатура —
 * `(аргументы…, Composer, $changed: Int…)`; нулевой `$changed` значит «не знаю, сравнивай сам».
 * Без типов Compose: composable-обёртку каждый отрисовщик держит у себя, скомпилированной под свою
 * платформу, а здесь — только сборка аргументов.
 */
fun invokePreview(method: Method, arguments: List<Any?>, composer: Any) {
    val changed = Array<Any?>(method.parameterCount - arguments.size - 1) { 0 }
    try {
        method.invoke(null, *arguments.toTypedArray(), composer, *changed)
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }
}
