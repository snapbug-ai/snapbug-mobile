package io.snapbug.artboard.gradle

import org.gradle.api.DomainObjectCollection
import org.gradle.api.Project
import org.gradle.api.file.FileCollection
import org.gradle.api.file.SourceDirectorySet
import java.io.File

/**
 * JVM-компиляция `main` модуля клиента — через reflection, без типов Kotlin Gradle Plugin.
 *
 * Плагин подключается в settings.gradle.kts (или init-скриптом), и его классы грузит загрузчик
 * настроек. Kotlin Gradle Plugin клиента лежит в загрузчике корневого проекта — дочернем, — и
 * оттуда его классы не видны: прямая ссылка на `KotlinMultiplatformExtension` падает с
 * `NoClassDefFoundError`. Методы ниже — публичный API KGP, стабильный с Kotlin 1.9.
 */
class KotlinCompilationView(private val compilation: Any) {
    val runtimeConfigurationName: String get() = call(compilation, "getRuntimeDependencyConfigurationName") as String
    val classesDirs: FileCollection get() = call(output, "getClassesDirs") as FileCollection
    val allOutputs: FileCollection get() = call(output, "getAllOutputs") as FileCollection
    val runtimeFiles: FileCollection get() = call(compilation, "getRuntimeDependencyFiles") as FileCollection

    val sourceDirs: List<File>
        get() = (call(compilation, "getAllKotlinSourceSets") as Iterable<*>)
            .flatMap { (call(it!!, "getKotlin") as SourceDirectorySet).srcDirs }

    private val output: Any get() = call(compilation, "getOutput")

    companion object {
        /** Вызывает [action] для `main`-компиляции каждого JVM-таргета модуля, по мере их появления. */
        fun forEachJvmMain(project: Project, action: (KotlinCompilationView) -> Unit) =
            forEachCompilation(project, platform = "jvm", compilation = "main", action)

        /** Вызывает [action] для компиляции Android-варианта [variant] (`debug`, `freeDebug`). */
        fun forEachAndroid(project: Project, variant: String, action: (KotlinCompilationView) -> Unit) =
            forEachCompilation(project, platform = "androidJvm", compilation = variant, action)

        private fun forEachCompilation(
            project: Project,
            platform: String,
            compilation: String,
            action: (KotlinCompilationView) -> Unit,
        ) {
            val kotlin = project.extensions.findByName("kotlin") ?: return
            val targets: List<Any> = when {
                kotlin.javaClass.methods.any { it.name == "getTargets" } -> listOf(call(kotlin, "getTargets"))
                kotlin.javaClass.methods.any { it.name == "getTarget" } -> listOf(call(kotlin, "getTarget"))
                else -> return
            }
            for (holder in targets) {
                val each: (Any) -> Unit = { target ->
                    if (call(target, "getPlatformType").toString() == platform) {
                        @Suppress("UNCHECKED_CAST")
                        (call(target, "getCompilations") as DomainObjectCollection<Any>).all { c ->
                            if (call(c, "getName") == compilation) action(KotlinCompilationView(c))
                        }
                    }
                }
                @Suppress("UNCHECKED_CAST")
                if (holder is DomainObjectCollection<*>) (holder as DomainObjectCollection<Any>).all(each) else each(holder)
            }
        }

        private fun call(target: Any, method: String): Any {
            val m = target.javaClass.getMethod(method)
            // Класс реализации бывает непубличным, хотя метод — из публичного интерфейса.
            runCatching { m.isAccessible = true }
            return m.invoke(target) ?: error("Kotlin Gradle Plugin: $method вернул null у ${target.javaClass.name}")
        }
    }
}
