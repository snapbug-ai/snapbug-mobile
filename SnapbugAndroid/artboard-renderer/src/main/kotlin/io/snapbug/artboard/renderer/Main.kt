package io.snapbug.artboard.renderer

import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.security.MessageDigest
import kotlin.system.exitProcess

/**
 * Точка входа процесса рендера. Gradle-плагин запускает её на classpath модуля клиента;
 * результат — `frames.json` и PNG в `frames` внутри каталога `--out`. Склейку модулей в один снимок
 * делает плагин.
 */
fun main(args: Array<String>) {
    val options = try {
        RenderOptions.parse(args.toList())
    } catch (e: IllegalArgumentException) {
        System.err.println("snapbug-artboard: ${e.message}")
        exitProcess(2)
    }
    val loader = Thread.currentThread().contextClassLoader ?: ModuleRenderer::class.java.classLoader
    val summary = TimedBackend(options.timeoutMs, loader) { FrameRenderer(options.scale) }.use { backend ->
        ModuleRenderer(options, backend, loader).run()
    }
    println(
        "snapbug-artboard ${options.module}: превью ${summary.previews}, кадров ${summary.ok + summary.failed}, " +
            "упало ${summary.failed}",
    )
}

data class RenderOptions(
    val module: String,
    val out: File,
    val classDirs: List<File>,
    val sourceRoots: List<File>,
    val repoRoot: File,
    val locales: List<String>,
    val themes: List<String>,
    val scale: Float,
    val screenWidthDp: Int,
    val screenHeightDp: Int,
    val componentMaxDp: Int,
    val timeoutMs: Long,
) {
    companion object {
        fun parse(args: List<String>): RenderOptions {
            val map = args.chunked(2).associate { pair ->
                require(pair.size == 2 && pair[0].startsWith("--")) { "аргументы — пары «--ключ значение»: $args" }
                pair[0].removePrefix("--") to pair[1]
            }
            fun req(k: String) = requireNotNull(map[k]) { "нет --$k" }
            fun files(k: String) = map[k].orEmpty().split(File.pathSeparator).filter(String::isNotBlank).map(::File)
            fun list(k: String) = map[k].orEmpty().split(',').map(String::trim).filter(String::isNotEmpty)
            val themes = list("themes").ifEmpty { listOf("light") }
            require(themes.all { it == "light" || it == "dark" }) { "--themes: light и/или dark" }
            return RenderOptions(
                module = req("module"),
                out = File(req("out")),
                classDirs = files("classes"),
                sourceRoots = files("sources"),
                repoRoot = File(req("root")),
                locales = list("locales"),
                themes = themes,
                scale = map["scale"]?.toFloat() ?: 2f,
                screenWidthDp = map["screen-width"]?.toInt() ?: 402,
                screenHeightDp = map["screen-height"]?.toInt() ?: 874,
                componentMaxDp = map["component-max"]?.toInt() ?: 1200,
                timeoutMs = map["timeout-ms"]?.toLong() ?: 20_000,
            )
        }
    }
}

class RenderSummary(val previews: Int, val ok: Int, val failed: Int)

/**
 * Рисует все превью модуля через [backend] и пишет `frames.json`. [loader] — загрузчик классов
 * модуля клиента: через него читаются превью и провайдеры `@PreviewParameter`.
 */
class ModuleRenderer(
    private val options: RenderOptions,
    private val backend: FrameBackend,
    private val loader: ClassLoader,
) {
    private val sources = SourceIndex(options.sourceRoots, options.repoRoot)

    fun run(): RenderSummary {
        val framesDir = File(options.out, "frames")
        framesDir.deleteRecursively()
        framesDir.mkdirs()

        val scanner = PreviewScanner { internalName ->
            loader.getResourceAsStream("$internalName.class")?.use { it.readBytes() }
        }
        val methods = scanner.scan(options.classDirs)
        val frames = mutableListOf<Map<String, Any?>>()
        val usedIds = HashSet<String>()
        val reported = HashSet<String>()
        var ok = 0
        var failed = 0

        for (method in methods) {
            // Параметр value-класса (`Color`, `Dp`) добавляет к имени функции хвост `-8_81llA`.
            val functionName = method.methodName.substringBefore('-')
            val fqn = "${method.className.substringBeforeLast('.', "")}.$functionName".removePrefix(".")
            val source = sources.resolve(method.className, method.sourceFile)
            // Значения провайдера читаются один раз на функцию: каждое даёт свой набор кадров.
            val values = method.parameter?.let(::previewValues) ?: listOf(PreviewValue())
            val authorThemes = method.previews.any { it.isNight }
            method.previews.forEachIndexed { previewIndex, params ->
                val identity = identifyPreview(functionName, params.name)
                val isScreen = identity.kind == PreviewIdentity.Kind.SCREEN
                val locales: List<String?> = params.locale?.takeIf(String::isNotBlank)?.let(::listOf)
                    ?: options.locales.ifEmpty { listOf(null) }
                // Пара «светлый + ночной @Preview» — темы задал автор: тёмный вариант светлого
                // превью повторил бы ночной.
                val themes = when {
                    params.isNight -> listOf("dark")
                    authorThemes -> listOf("light")
                    else -> options.themes
                }
                for (value in values) for (locale in locales) for (theme in themes) {
                    val variant = buildList {
                        if (method.previews.size > 1) add("p$previewIndex")
                        value.index?.let { add("v$it") }
                        locale?.let(::add)
                        add(theme)
                    }.joinToString(".")
                    val id = uniqueId("${slug(options.module)}.$fqn.$variant", usedIds)
                    val frame = linkedMapOf<String, Any?>(
                        "id" to id,
                        "screen" to identity.screen,
                        "state" to (value.label?.let { "${identity.state} · $it" } ?: identity.state),
                        "kind" to identity.kind.wire,
                        "module" to options.module,
                        "group" to params.group?.takeIf(String::isNotBlank),
                        "source" to linkedMapOf("file" to source, "line" to method.line, "symbol" to fqn)
                            .filterValues { it != null },
                        "theme" to theme,
                        "locale" to locale,
                    )
                    val outcome = value.error?.let { Result.failure(it) }
                        ?: renderOne(method, params, value.arguments, isScreen, theme == "dark", locale)
                    outcome.fold(
                        onSuccess = { rendered ->
                            val name = "${fileSlug(id)}.png"
                            File(framesDir, name).writeBytes(rendered.png)
                            frame["device"] = linkedMapOf(
                                "widthDp" to rendered.widthDp,
                                "heightDp" to rendered.heightDp,
                                "scale" to options.scale,
                            )
                            frame["status"] = "ok"
                            frame["image"] = "frames/$name"
                            ok++
                        },
                        onFailure = { error ->
                            frame["status"] = "failed"
                            frame["error"] = describe(error)
                            // В кадре — одна строка причины; полный стек нужен, чтобы её найти. Каждую
                            // причину — один раз: одна поломка обычно роняет десятки кадров.
                            if (reported.add(frame["error"] as String)) {
                                System.err.println("snapbug-artboard: кадр $id не отрисовался:")
                                error.printStackTrace()
                            }
                            failed++
                        },
                    )
                    // `screen` обязателен в формате и у компонента равен null — его не выбрасываем.
                    frames += frame.filter { (key, value) -> value != null || key == "screen" }
                }
            }
        }
        File(options.out, "frames.json").writeText(
            Json.write(linkedMapOf("module" to options.module, "frames" to frames)),
        )
        return RenderSummary(methods.size, ok, failed)
    }

    private fun renderOne(
        method: PreviewMethod,
        params: PreviewParams,
        arguments: List<Any?>,
        isScreen: Boolean,
        isDark: Boolean,
        locale: String?,
    ): Result<RenderedFrame> = runCatching {
        require(method.isStatic) { "превью внутри класса не поддерживается — нужна функция верхнего уровня" }
        require(method.valueParameters == arguments.size) {
            "у превью параметры без @PreviewParameter — подставить нечего"
        }
        val reflected = resolve(method)
        val adapted = arguments.mapIndexed { i, value ->
            val type = reflected.parameterTypes[i]
            adaptArgument(type, value).also { arg ->
                // Иначе reflection скажет лишь «argument type mismatch» — без имён типов.
                require(arg == null || boxed(type).isInstance(arg)) {
                    "провайдер отдал ${arg!!.javaClass.name}, а параметр превью — ${type.name}"
                }
            }
        }
        val request = FrameRequest(
            method = reflected,
            isScreen = isScreen || (params.widthDp > 0 && params.heightDp > 0),
            widthDp = params.widthDp.takeIf { it > 0 } ?: if (isScreen) options.screenWidthDp else options.componentMaxDp,
            heightDp = params.heightDp.takeIf { it > 0 } ?: if (isScreen) options.screenHeightDp else options.componentMaxDp,
            isDark = isDark,
            localeTag = locale,
            background = if (params.showBackground) params.backgroundColor.takeIf { it != 0L } ?: 0xFFFFFFFF else null,
            arguments = adapted,
        )
        backend.render(request)
    }

    /**
     * Значения `@PreviewParameter`: провайдер — класс с конструктором без параметров или `object`.
     * Не создался или пуст — одно «значение» с ошибкой, и кадры превью честно падают с причиной.
     */
    private fun previewValues(ref: PreviewParameterRef): List<PreviewValue> = runCatching {
        val cls = Class.forName(ref.providerClass, true, loader)
        val provider = cls.declaredFields
            .firstOrNull { it.name == "INSTANCE" && Modifier.isStatic(it.modifiers) }
            ?.apply { isAccessible = true }?.get(null)
            ?: cls.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        val getValues = cls.getMethod("getValues").apply { isAccessible = true }
        // Бесконечную последовательность ограничивает потолок, а не только `limit` аннотации.
        val values = (getValues.invoke(provider) as Sequence<*>).take(minOf(ref.limit, MAX_PARAMETER_VALUES)).toList()
        check(values.isNotEmpty()) { "провайдер ${cls.simpleName} не дал ни одного значения" }
        // `getDisplayName` есть в Compose Multiplatform ≥ 1.11; без него и при пустом имени — номер.
        val displayName = cls.methods.firstOrNull { it.name == "getDisplayName" && it.parameterCount == 1 }
        values.mapIndexed { i, v ->
            val name = runCatching { displayName?.invoke(provider, i) as? String }.getOrNull()
            PreviewValue(arguments = listOf(v), index = i, label = name?.takeIf(String::isNotBlank) ?: "${i + 1}")
        }
    }.getOrElse { listOf(PreviewValue(error = it)) }

    private fun resolve(method: PreviewMethod): Method {
        val cls = Class.forName(method.className, false, loader)
        val m = cls.declaredMethods.first { it.name == method.methodName && Modifier.isStatic(it.modifiers) }
        m.isAccessible = true
        return m
    }
}

/**
 * Значение под тип параметра. Параметр value-класса (`Color`, `Dp`) после компиляции — его содержимое
 * (`long`, `float`), а провайдер отдаёт упакованный объект: распаковываем через `unbox-impl`.
 */
internal fun adaptArgument(type: Class<*>, value: Any?): Any? {
    if (value == null || boxed(type).isInstance(value)) return value
    val unbox = value.javaClass.declaredMethods.firstOrNull { it.name == "unbox-impl" && it.parameterCount == 0 }
        ?: return value
    unbox.isAccessible = true
    return unbox.invoke(value)
}

private fun boxed(type: Class<*>): Class<*> = if (type.isPrimitive) type.kotlin.javaObjectType else type

/** Одно значение параметра превью; у превью без параметра — пустое. */
private class PreviewValue(
    val arguments: List<Any?> = emptyList(),
    val index: Int? = null,
    val label: String? = null,
    val error: Throwable? = null,
)

/** Потолок значений одного `@PreviewParameter` — провайдер может отдавать бесконечную последовательность. */
private const val MAX_PARAMETER_VALUES = 100

/** Первая строка причины: имя исключения и сообщение. Причина падения — по цепочке до корня. */
internal fun describe(error: Throwable): String {
    var root = error
    while (root.cause != null && root.cause !== root) root = root.cause!!
    val text = root.message?.lineSequence()?.firstOrNull()?.takeIf(String::isNotBlank)
    return (if (text != null) "${root.javaClass.simpleName}: $text" else root.javaClass.name).take(400)
}

private val ID_UNSAFE = Regex("[^A-Za-z0-9._:-]")

/** `:ui:feature:auth` → `ui-feature-auth`. */
internal fun slug(module: String): String = module.trim(':').replace(':', '-').ifEmpty { "root" }

private fun fileSlug(id: String): String = id.replace(':', '-')

/** id кадра по правилам формата: «._:-», буквы и цифры, до 200 символов, без повторов. */
internal fun uniqueId(raw: String, used: MutableSet<String>): String {
    var id = raw.replace(ID_UNSAFE, "_")
    if (id.length > 200) id = id.take(180) + "." + sha(id).take(12)
    var candidate = id
    var n = 2
    while (!used.add(candidate)) candidate = "$id.$n".also { n++ }
    return candidate
}

private fun sha(s: String): String =
    MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

/** Путь исходника превью от корня репозитория: по пакету класса и имени файла из class-файла. */
internal class SourceIndex(private val roots: List<File>, private val repoRoot: File) {
    private val byName: Map<String, List<File>> by lazy {
        roots.filter(File::isDirectory)
            .flatMap { root -> root.walkTopDown().filter { it.isFile && (it.extension == "kt" || it.extension == "java") } }
            .groupBy { it.name }
    }

    fun resolve(className: String, sourceFile: String?): String? {
        if (sourceFile == null) return null
        val packagePath = className.substringBeforeLast('.', "").replace('.', '/')
        val direct = roots.map { File(it, "$packagePath/$sourceFile") }.firstOrNull(File::isFile)
        val file = direct
            ?: byName[sourceFile]?.let { candidates ->
                candidates.firstOrNull { it.parentFile.path.replace(File.separatorChar, '/').endsWith(packagePath) }
                    ?: candidates.singleOrNull()
            }
            ?: return null
        return file.relativeToOrNull(repoRoot)?.path?.replace(File.separatorChar, '/')
    }
}
