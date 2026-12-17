package io.snapbug.artboard.renderer

import org.jetbrains.skia.Image
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PreviewNamingTest {
    @Test
    fun `экран и состояние берутся из имени превью`() {
        assertEquals(PreviewIdentity(PreviewIdentity.Kind.SCREEN, "LoginScreen", "Error"), identifyPreview("LoginScreenErrorPreview", null))
        assertEquals(PreviewIdentity(PreviewIdentity.Kind.SCREEN, "LoginScreen", "default"), identifyPreview("LoginScreenPreview", ""))
        assertEquals(PreviewIdentity(PreviewIdentity.Kind.SCREEN, "LoginScreen", "Пусто"), identifyPreview("LoginScreenPreview", "Пусто"))
    }

    @Test
    fun `без слова экрана превью — компонент`() {
        assertEquals(PreviewIdentity(PreviewIdentity.Kind.COMPONENT, null, "Avatar"), identifyPreview("AvatarPreview", null))
        assertEquals(PreviewIdentity.Kind.SCREEN, identifyPreview("CheckoutPreview", "Empty Page").kind)
    }

    @Test
    fun `id кадра по правилам формата и без повторов`() {
        val used = HashSet<String>()
        assertEquals("ui-auth.a.b_c.light", uniqueId("ui-auth.a.b c.light", used))
        assertEquals("ui-auth.a.b_c.light.2", uniqueId("ui-auth.a.b c.light", used))
        assertTrue(uniqueId("x".repeat(300), used).length <= 200)
        assertEquals("ui-feature-auth", slug(":ui:feature:auth"))
    }
}

class ModuleRendererTest {
    private val testClasses = File(
        Class.forName("io.snapbug.artboard.renderer.fixtures.PreviewsKt").protectionDomain.codeSource.location.toURI(),
    )

    private fun render(themes: List<String>): Pair<File, String> {
        val out = Files.createTempDirectory("artboard").toFile()
        val repo = File(System.getProperty("user.dir"))
        val options = RenderOptions.parse(
            listOf(
                "--module", ":fixtures",
                "--out", out.path,
                "--classes", testClasses.path,
                "--sources", File(repo, "src/test/kotlin").path,
                "--root", repo.path,
                "--themes", themes.joinToString(","),
                "--scale", "1",
            ),
        )
        val loader = Thread.currentThread().contextClassLoader
        TimedBackend(options.timeoutMs, loader) { FrameRenderer(options.scale) }.use { backend ->
            ModuleRenderer(options, backend, loader).run()
        }
        return out to File(out, "frames.json").readText()
    }

    @Test
    fun `рисует превью, упавшие записывает с причиной`() {
        val (out, json) = render(listOf("light", "dark"))
        // Экран в двух темах; упавшее и с параметром — failed с причиной.
        assertTrue("\"screen\": \"LoginScreen\"" in json, json)
        assertTrue("IllegalStateException: Koin is not started" in json, json)
        assertTrue("параметры без @PreviewParameter" in json, json)
        // Исходник — путь от корня модуля и строка.
        assertTrue("\"file\": \"src/test/kotlin/io/snapbug/artboard/renderer/fixtures/Previews.kt\"" in json, json)

        assertTrue("\"status\": \"ok\"" in json.substringAfter("LoginScreenErrorPreview.light").substringBefore("}\n    }"), json)
        val light = image(out, "fixtures.io.snapbug.artboard.renderer.fixtures.LoginScreenErrorPreview.light")
        val dark = image(out, "fixtures.io.snapbug.artboard.renderer.fixtures.LoginScreenErrorPreview.dark")
        assertEquals(402, light.width)
        assertEquals(874, light.height)
        assertEquals(0xFFFFFFFF.toInt(), pixel(light))
        assertEquals(0xFF000000.toInt(), pixel(dark))
    }

    @Test
    fun `кадр дожидается корутины превью, прыгающей на другой поток`() {
        // Ошибки в чужих потоках не роняют тест сами — собираем их обработчиком и проверяем, что их нет.
        val foreign = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> foreign += e }
        val (out, json) = try {
            render(listOf("light"))
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
        }
        assertTrue(foreign.isEmpty(), foreign.joinToString { it.toString() })
        assertTrue("\"status\": \"ok\"" in json.substringAfter("AsyncLoadedScreenPreview.light").substringBefore("}\n    }"), json)
        val image = image(out, "fixtures.io.snapbug.artboard.renderer.fixtures.AsyncLoadedScreenPreview.light")
        assertEquals(0xFF00FF00.toInt(), pixel(image))
    }

    @Test
    fun `компонент обрезается по содержимому, два @Preview дают два кадра`() {
        val (out, json) = render(listOf("light"))
        val avatar = image(out, "fixtures.io.snapbug.artboard.renderer.fixtures.AvatarPreview.light")
        assertEquals(40, avatar.width)
        assertEquals(40, avatar.height)
        assertTrue("\"state\": \"Квадрат\"" in json, json)
        // У компонента экрана нет, но поле обязательно: Flow отвергает кадр без него.
        assertTrue("\"screen\": null" in json, json)
        assertTrue(File(out, "frames/fixtures.io.snapbug.artboard.renderer.fixtures.TwiceComponentPreview.p0.light.png").isFile)
        assertTrue(File(out, "frames/fixtures.io.snapbug.artboard.renderer.fixtures.TwiceComponentPreview.p1.light.png").isFile)
        // Тёмных кадров у обычных превью нет, когда темы — только светлая.
        assertTrue(!File(out, "frames/fixtures.io.snapbug.artboard.renderer.fixtures.TwiceComponentPreview.p0.dark.png").exists())
    }

    @Test
    fun `светлый и ночной @Preview дают по кадру, без лишнего тёмного`() {
        val (out, _) = render(listOf("light", "dark"))
        val prefix = "frames/fixtures.io.snapbug.artboard.renderer.fixtures.LightAndNightPreview"
        assertTrue(File(out, "$prefix.p0.light.png").isFile)
        assertTrue(File(out, "$prefix.p1.dark.png").isFile)
        assertTrue(!File(out, "$prefix.p0.dark.png").exists())
    }

    @Test
    fun `@PreviewParameter даёт кадр на каждое значение провайдера`() {
        val (out, json) = render(listOf("light"))
        val prefix = "fixtures.io.snapbug.artboard.renderer.fixtures"
        // Value-класс: имя функции с хвостом, аргумент распакован; limit = 2 из трёх значений.
        assertEquals(0xFFFF0000.toInt(), pixel(image(out, "$prefix.SwatchPreview.v0.light")))
        assertEquals(0xFF00FF00.toInt(), pixel(image(out, "$prefix.SwatchPreview.v1.light")))
        assertTrue(!File(out, "frames/$prefix.SwatchPreview.v2.light.png").exists())
        assertTrue("\"state\": \"Swatch · 2\"" in json, json)
        // Object-провайдер с подписями; экран берёт значение как состояние.
        val first = image(out, "$prefix.GreetingScreenPreview.v0.light")
        val second = image(out, "$prefix.GreetingScreenPreview.v1.light")
        assertEquals(0xFFFF0000.toInt(), pixelAt(first, 2, 2))
        assertEquals(0xFF0000FF.toInt(), pixelAt(second, 2, 2))
        assertTrue("\"state\": \"default · Имя 2\"" in json, json)
        // Пустой провайдер — упавший кадр с причиной, а не тишина.
        assertTrue("провайдер EmptyProvider не дал ни одного значения" in json, json)
    }

    private fun image(out: File, id: String): Image = Image.makeFromEncoded(File(out, "frames/$id.png").readBytes())

    private fun pixel(image: Image): Int = pixelAt(image, image.width / 2, image.height / 2)

    private fun pixelAt(image: Image, x: Int, y: Int): Int = org.jetbrains.skia.Bitmap.makeFromImage(image).getColor(x, y)
}
