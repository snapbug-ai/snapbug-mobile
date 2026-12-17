package io.snapbug.artboard.android

import android.app.Application
import io.snapbug.artboard.renderer.ModuleRenderer
import io.snapbug.artboard.renderer.RenderOptions
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Рендер Android-модуля под Robolectric. Плагин запускает этот класс через `JUnitCore` на
 * юнит-тестовом classpath модуля клиента: там его код, ресурсы и зависимости.
 *
 * Один тест на весь модуль: превью, упавшее при отрисовке, становится упавшим кадром в
 * `frames.json`, а не упавшим тестом. Тест падает, только если рендер не смог начаться.
 *
 * `application = Application::class` — не запускать `Application` клиента: у приложений он
 * поднимает DI, аналитику и сеть, а превью ничего из этого не нужно.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [ROBOLECTRIC_SDK], application = Application::class)
class ArtboardAndroidRender {
    @Test
    fun render() {
        val args = System.getProperty(ARGS_PROPERTY)
            ?: error("нет -D$ARGS_PROPERTY: класс запускает Gradle-плагин ai.snapbug.artboard")
        val options = RenderOptions.parse(args.split(ARGS_SEPARATOR))
        val loader = javaClass.classLoader ?: error("нет загрузчика классов")
        val backend = AndroidFrameBackend(options.scale, options.screenWidthDp, options.screenHeightDp)
        val summary = ModuleRenderer(options, backend, loader).run()
        println(
            "snapbug-artboard ${options.module}: превью ${summary.previews}, " +
                "кадров ${summary.ok + summary.failed}, упало ${summary.failed}",
        )
    }

    companion object {
        /**
         * Аргументы рендера — те же, что у JVM-рендера в командной строке, через [ARGS_SEPARATOR]:
         * символ-разделитель, которого не бывает в путях. Совпадают с плагином `ai.snapbug.artboard`.
         */
        const val ARGS_PROPERTY = "snapbug.artboard.args"
        const val ARGS_SEPARATOR = "\u001F"
    }
}

/**
 * SDK под Robolectric задан явно: по умолчанию он берёт targetSdk клиента, а свежий targetSdk
 * Robolectric может ещё не поддерживать — тогда не нарисуется ни одно превью.
 */
private const val ROBOLECTRIC_SDK = 35
