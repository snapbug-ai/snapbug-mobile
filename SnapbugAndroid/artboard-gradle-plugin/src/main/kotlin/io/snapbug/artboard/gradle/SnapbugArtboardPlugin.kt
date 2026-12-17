package io.snapbug.artboard.gradle

import org.gradle.api.GradleException
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.initialization.Settings
import org.gradle.api.invocation.Gradle
import org.gradle.api.plugins.ExtensionAware
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.JavaExec
import org.gradle.api.tasks.testing.Test
import org.gradle.process.CommandLineArgumentProvider
import java.io.File
import java.util.Properties

/** Настройки в `settings.gradle.kts` клиента: `snapbugArtboard { locales.set(listOf("ru", "en")) }`. */
abstract class SnapbugArtboardExtension {
    /** Локали кадров. Пусто — локаль системы, без поля `locale` в кадре. */
    abstract val locales: ListProperty<String>

    /**
     * Темы кадров JVM-модулей: `light`, `dark`. У Android-модулей темы — только из аннотаций превью
     * (обычная — светлая, `uiMode = NIGHT` — тёмная).
     */
    abstract val themes: ListProperty<String>

    /** Плотность пикселей картинок. */
    abstract val scale: Property<Float>

    /** Размер экрана в dp для превью экранов без своего размера. */
    abstract val screenWidthDp: Property<Int>
    abstract val screenHeightDp: Property<Int>

    /** Модули, которые не рисовать: `":ui:app"`. */
    abstract val exclude: SetProperty<String>

    /** Платформа приложения в снимке: `android`, `ios` или `web`. */
    abstract val platform: Property<String>

    /** Сколько ждать одно превью, мс. Зависшее превью становится упавшим кадром. */
    abstract val timeoutMs: Property<Long>
}

/**
 * `plugins { id("ai.snapbug.artboard") }` в settings.gradle.kts.
 *
 * В каждом модуле с Compose появляется задача `snapbugArtboardRender`, в корне — `snapbugArtboard`:
 * рисует все модули и склеивает их в один снимок формата Snapbug в `build/snapbug/artboard/snapshot`.
 *
 * Модуль с JVM-таргетом рисуется на JVM через `ImageComposeScene` (`snapbug-artboard-renderer`).
 * Android-модуль без JVM-таргета — под Robolectric (`snapbug-artboard-renderer-android`) на
 * юнит-тестовом classpath модуля. Для этого плагин в памяти добавляет рендер в `testImplementation`
 * и включает `includeAndroidResources` — только в том запуске Gradle, где запрошен артборд:
 * обычные сборки и тесты клиента идут как без плагина, файлы проекта не меняются.
 */
class SnapbugArtboardPlugin : Plugin<Settings> {
    override fun apply(settings: Settings) {
        val ext = settings.extensions.create("snapbugArtboard", SnapbugArtboardExtension::class.java).apply {
            locales.convention(emptyList())
            themes.convention(listOf("light", "dark"))
            scale.convention(2f)
            screenWidthDp.convention(402)
            screenHeightDp.convention(874)
            exclude.convention(emptySet())
            platform.convention("android")
            timeoutMs.convention(20_000L)
        }
        val versions = Properties().apply {
            SnapbugArtboardPlugin::class.java.getResourceAsStream("/snapbug-artboard.properties")!!.use(::load)
        }
        val group = versions.getProperty("groupId")
        val renderer = "$group:snapbug-artboard-renderer:${versions.getProperty("rendererVersion")}"
        val rendererAndroid = "$group:snapbug-artboard-renderer-android:${versions.getProperty("rendererAndroidVersion")}"
        // The command line belongs to the root build; an included build sees its own, empty one.
        val rootGradle = rootOf(settings.gradle)
        val requested = rootGradle.startParameter.taskNames.any { it.substringAfterLast(':') in TASK_NAMES }
        val pluginBuilds = pluginBuilds(rootGradle).apply { add(settings.rootDir.canonicalPath) }
        val repoRoot = git(settings, "rev-parse", "--show-toplevel").orElse(settings.rootDir.path)

        settings.gradle.rootProject { root ->
            root.tasks.register(AGGREGATE, SnapbugArtboardTask::class.java) { task ->
                task.group = GROUP
                task.description = "Рисует все @Preview и собирает снимок артборда Snapbug"
                task.commit.set(git(settings, "rev-parse", "HEAD"))
                task.platform.set(ext.platform)
                // Fixed path, not buildDirectory: the including build and the Snapbug daemon look for it here.
                task.outputDir.set(root.layout.projectDirectory.dir(SNAPSHOT_PATH))
                // Builds pulled in with includeBuild: each renders its own modules (the init script or its
                // settings applies the plugin there too), this one merges their snapshots. Only direct
                // includes: a nested build is merged by the build that includes it.
                for (build in root.gradle.includedBuilds) {
                    if (build.projectDir.canonicalPath !in pluginBuilds) continue
                    task.dependsOn(build.task(":$AGGREGATE"))
                    task.includedSnapshots.put(build.name, File(build.projectDir, SNAPSHOT_PATH).path)
                    task.includedSnapshotFiles.from(File(build.projectDir, SNAPSHOT_PATH))
                }
            }
        }
        settings.gradle.allprojects { project ->
            // Только модули с Compose: превью без него не бывает, а JVM-модулей без UI в проекте много.
            project.pluginManager.withPlugin("org.jetbrains.kotlin.plugin.compose") {
                for (kotlinPlugin in listOf("org.jetbrains.kotlin.multiplatform", "org.jetbrains.kotlin.jvm")) {
                    project.pluginManager.withPlugin(kotlinPlugin) {
                        KotlinCompilationView.forEachJvmMain(project) { compilation ->
                            registerRender(project, compilation, ext, renderer, repoRoot)
                        }
                    }
                }
                for (androidPlugin in ANDROID_PLUGINS) {
                    project.pluginManager.withPlugin(androidPlugin) {
                        prepareAndroid(project, ext, rendererAndroid, repoRoot, requested)
                    }
                }
            }
        }
    }

    private fun registerRender(
        project: Project,
        compilation: KotlinCompilationView,
        ext: SnapbugArtboardExtension,
        renderer: String,
        repoRoot: Provider<String>,
    ) {
        // Два JVM-таргета в одном модуле — рисуем первый: превью у них общие.
        if (project.tasks.names.contains(RENDER)) return
        if (project.path in ext.exclude.get()) return

        val runtime = project.configurations.getByName(compilation.runtimeConfigurationName)
        val rendererClasspath = project.configurations.create("snapbugArtboardRenderer") { conf ->
            conf.isCanBeConsumed = false
            conf.description = "Рендер артборда Snapbug и нативная Skia под версию Compose модуля"
            conf.dependencies.add(project.dependencies.create(renderer))
            // Нативная часть Skia (обычно её приносит compose.desktop.currentOs) — той же версии, что
            // skiko в модуле: разные версии Java- и нативной части Skia несовместимы.
            conf.withDependencies { deps ->
                val skiko = runtime.incoming.resolutionResult.allComponents
                    .mapNotNull { it.moduleVersion }
                    .firstOrNull { it.group == "org.jetbrains.skiko" && it.name == "skiko-awt" }
                if (skiko != null) {
                    deps.add(project.dependencies.create("org.jetbrains.skiko:skiko-awt-runtime-${hostPlatform()}:${skiko.version}"))
                }
            }
        }

        val render = project.tasks.register(RENDER, JavaExec::class.java) { task ->
            task.description = "Рисует @Preview модуля в кадры артборда Snapbug"
            task.classpath = project.files(compilation.allOutputs, compilation.runtimeFiles, rendererClasspath)
            task.mainClass.set("io.snapbug.artboard.renderer.MainKt")
            task.jvmArgs("-Djava.awt.headless=true")
            task.maxHeapSize = "2g"
            task.argumentProviders.add(configureRender(task, project, compilation, ext, repoRoot, ext.themes))
        }
        project.rootProject.tasks.named(AGGREGATE, SnapbugArtboardTask::class.java).configure {
            it.moduleOutputs.from(render)
        }
    }

    /**
     * Android-модуль: зависимости и ресурсы для Robolectric — сразу, пока AGP не создал задачи
     * (он читает `testOptions` в своём afterEvaluate); задачу — после, когда видно, нет ли у модуля
     * JVM-таргета: его рисует JVM-рендер, он быстрее.
     */
    private fun prepareAndroid(
        project: Project,
        ext: SnapbugArtboardExtension,
        rendererAndroid: String,
        repoRoot: Provider<String>,
        requested: Boolean,
    ) {
        if (project.extensions.extraProperties.has(ANDROID_PREPARED)) return
        project.extensions.extraProperties.set(ANDROID_PREPARED, true)
        if (requested && project.configurations.findByName("testImplementation") != null) {
            project.dependencies.add("testImplementation", rendererAndroid)
            includeAndroidResources(project)
        }
        project.afterEvaluate {
            if (project.tasks.names.contains(RENDER) || project.path in ext.exclude.get()) return@afterEvaluate
            // Вариант debug — с ним клиент работает каждый день; при флейворах — первый по имени.
            val unitTest = project.tasks.names.filter { ANDROID_UNIT_TEST.matches(it) }.minOrNull() ?: return@afterEvaluate
            val variant = (ANDROID_UNIT_TEST.matchEntire(unitTest)!!.groupValues[1] + "Debug")
                .replaceFirstChar(Char::lowercaseChar)
            KotlinCompilationView.forEachAndroid(project, variant) { compilation ->
                if (!project.tasks.names.contains(RENDER)) {
                    registerAndroidRender(project, compilation, unitTest, ext, repoRoot, requested)
                }
            }
        }
    }

    private fun registerAndroidRender(
        project: Project,
        compilation: KotlinCompilationView,
        unitTestName: String,
        ext: SnapbugArtboardExtension,
        repoRoot: Provider<String>,
        requested: Boolean,
    ) {
        val unitTest = project.tasks.named(unitTestName, Test::class.java)
        val render = project.tasks.register(RENDER, JavaExec::class.java) { task ->
            task.description = "Рисует @Preview Android-модуля в кадры артборда Snapbug (Robolectric)"
            // Classpath и JVM юнит-тестов модуля: код, R, ресурсы, зависимости и рендер. Берётся у задачи,
            // а не через неё: сами тесты клиента не запускаются (компилируются — они часть classpath).
            val test = unitTest.get()
            task.classpath = test.classpath
            task.javaLauncher.set(test.javaLauncher)
            task.jvmArgs(test.jvmArgs.orEmpty())
            task.systemProperties(test.systemProperties)
            task.maxHeapSize = "4g"
            task.mainClass.set("org.junit.runner.JUnitCore")
            task.args(ANDROID_ENTRY)
            // Темы — только из аннотаций превью (светлая и `uiMode = NIGHT`): Android-проекты задают их сами,
            // свои варианты к ним не добавляем.
            val themes = project.provider { listOf("light") }
            task.jvmArgumentProviders.add(AndroidRenderArguments(configureRender(task, project, compilation, ext, repoRoot, themes)))
            if (!requested) {
                task.doFirst {
                    throw GradleException(
                        "$RENDER: Android-рендер подключается, только когда задача $AGGREGATE или $RENDER " +
                            "названа в командной строке полным именем",
                    )
                }
            }
        }
        project.rootProject.tasks.named(AGGREGATE, SnapbugArtboardTask::class.java).configure {
            it.moduleOutputs.from(render)
        }
    }

    /** Входы, выход и аргументы рендера — общие у JVM- и Android-задачи. */
    private fun configureRender(
        task: JavaExec,
        project: Project,
        compilation: KotlinCompilationView,
        ext: SnapbugArtboardExtension,
        repoRoot: Provider<String>,
        themes: Provider<List<String>>,
    ): RenderArguments {
        val outDir = project.layout.buildDirectory.dir("snapbug/artboard/module")
        val classes = compilation.classesDirs
        val sources = project.files(project.provider { compilation.sourceDirs })
        task.group = GROUP
        task.inputs.files(sources).withPropertyName("sources")
        task.inputs.property("locales", ext.locales)
        task.inputs.property("themes", themes)
        task.inputs.property("scale", ext.scale)
        task.inputs.property("screen", ext.screenWidthDp.zip(ext.screenHeightDp) { w, h -> "${w}x$h" })
        task.outputs.dir(outDir)
        return RenderArguments(
            module = project.path,
            out = outDir.map { it.asFile.path },
            classes = project.provider { classes.files.joinToString(File.pathSeparator) },
            sources = project.provider { sources.files.joinToString(File.pathSeparator) },
            root = repoRoot,
            locales = ext.locales,
            themes = themes,
            scale = ext.scale,
            width = ext.screenWidthDp,
            height = ext.screenHeightDp,
            timeoutMs = ext.timeoutMs,
        )
    }

    /** `android.testOptions.unitTests.isIncludeAndroidResources = true` — через reflection, как и KGP. */
    private fun includeAndroidResources(project: Project) {
        val android = project.extensions.findByName("android") ?: return
        val unitTests = invoke(invoke(android, "getTestOptions"), "getUnitTests")
        unitTests.javaClass.getMethod("setIncludeAndroidResources", Boolean::class.javaPrimitiveType)
            .apply { isAccessible = true }
            .invoke(unitTests, true)
    }

    private fun invoke(target: Any, method: String): Any =
        target.javaClass.getMethod(method).apply { isAccessible = true }.invoke(target)
            ?: error("Android Gradle Plugin: $method вернул null у ${target.javaClass.name}")

    /** Аргументы рендера одним системным свойством: Robolectric запускает рендер как тест, без main(args). */
    private class AndroidRenderArguments(private val args: RenderArguments) : CommandLineArgumentProvider {
        override fun asArguments(): Iterable<String> =
            listOf("-D$ARGS_PROPERTY=" + args.asArguments().joinToString(ARGS_SEPARATOR))
    }

    private class RenderArguments(
        private val module: String,
        private val out: Provider<String>,
        private val classes: Provider<String>,
        private val sources: Provider<String>,
        private val root: Provider<String>,
        private val locales: Provider<List<String>>,
        private val themes: Provider<List<String>>,
        private val scale: Provider<Float>,
        private val width: Provider<Int>,
        private val height: Provider<Int>,
        private val timeoutMs: Provider<Long>,
    ) : CommandLineArgumentProvider {
        override fun asArguments(): Iterable<String> = listOf(
            "--module", module,
            "--out", out.get(),
            "--classes", classes.get(),
            "--sources", sources.get(),
            "--root", root.get(),
            "--locales", locales.get().joinToString(","),
            "--themes", themes.get().joinToString(","),
            "--scale", scale.get().toString(),
            "--screen-width", width.get().toString(),
            "--screen-height", height.get().toString(),
            "--timeout-ms", timeoutMs.get().toString(),
        )
    }

    private fun git(settings: Settings, vararg args: String): Provider<String> = settings.providers.exec { spec ->
        spec.commandLine(listOf("git") + args)
        spec.workingDir = settings.rootDir
        spec.isIgnoreExitValue = true
    }.standardOutput.asText.map { it.trim() }.filter { it.isNotEmpty() }

    companion object {
        const val GROUP = "snapbug"
        /** Snapshot of a build, relative to its root; an including build reads it from there. */
        const val SNAPSHOT_PATH = "build/snapbug/artboard/snapshot"
        private const val PLUGIN_BUILDS = "snapbugArtboardBuilds"

        private fun rootOf(gradle: Gradle): Gradle = generateSequence(gradle) { it.parent }.last()

        /** Root dirs of the builds of this invocation that applied the plugin; kept on the root build. */
        @Suppress("UNCHECKED_CAST")
        private fun pluginBuilds(root: Gradle): MutableSet<String> {
            val extra = (root as ExtensionAware).extensions.extraProperties
            synchronized(root) {
                if (!extra.has(PLUGIN_BUILDS)) extra.set(PLUGIN_BUILDS, java.util.concurrent.ConcurrentHashMap.newKeySet<String>())
            }
            return extra.get(PLUGIN_BUILDS) as MutableSet<String>
        }
        const val RENDER = "snapbugArtboardRender"
        const val AGGREGATE = "snapbugArtboard"
        private val TASK_NAMES = setOf(AGGREGATE, RENDER)
        private val ANDROID_PLUGINS = listOf("com.android.library", "com.android.application")
        private val ANDROID_UNIT_TEST = Regex("^test(\\w*)DebugUnitTest$")
        private const val ANDROID_PREPARED = "snapbugArtboardAndroidPrepared"
        private const val ANDROID_ENTRY = "io.snapbug.artboard.android.ArtboardAndroidRender"

        /** Совпадают с `ArtboardAndroidRender` в snapbug-artboard-renderer-android. */
        const val ARGS_PROPERTY = "snapbug.artboard.args"
        const val ARGS_SEPARATOR = "\u001F"

        /** Суффикс артефакта нативной Skia: `macos-arm64`, `linux-x64`, `windows-x64`. */
        fun hostPlatform(
            osName: String = System.getProperty("os.name"),
            arch: String = System.getProperty("os.arch"),
        ): String {
            val os = when {
                osName.startsWith("Mac", ignoreCase = true) -> "macos"
                osName.startsWith("Windows", ignoreCase = true) -> "windows"
                else -> "linux"
            }
            val cpu = if (arch == "aarch64" || arch == "arm64") "arm64" else "x64"
            return "$os-$cpu"
        }
    }
}
