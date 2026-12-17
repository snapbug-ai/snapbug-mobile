package io.snapbug.artboard.gradle

import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.time.Instant

/**
 * Склеивает кадры модулей в один снимок формата Snapbug: `manifest.json` и картинки в `frames/<модуль>/`.
 * Каталог снимка импортируется во вкладку «Артборд» Snapbug Flow.
 */
@DisableCachingByDefault(because = "Склейка дешевле, чем выгрузка из кэша")
abstract class SnapbugArtboardTask : DefaultTask() {
    /** Каталоги `build/snapbug/artboard/module` модулей: `frames.json` и картинки. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val moduleOutputs: ConfigurableFileCollection

    /** Snapshots of included builds by build name: their frames go under `frames/<build>/`. */
    @get:Input
    abstract val includedSnapshots: MapProperty<String, String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val includedSnapshotFiles: ConfigurableFileCollection

    @get:Input
    @get:Optional
    abstract val commit: Property<String>

    @get:Input
    abstract val platform: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun merge() {
        val commit = commit.orNull
            ?: throw GradleException("snapbugArtboard: снимок привязывается к коммиту, нужен git-репозиторий с коммитами")
        val result = mergeSnapshot(
            moduleDirs = moduleOutputs.files.filter { File(it, "frames.json").isFile }.sortedBy { it.path },
            out = outputDir.get().asFile,
            commit = commit,
            platform = platform.get(),
            generatedAt = Instant.now().toString(),
            includedSnapshots = includedSnapshots.get().mapValues { File(it.value) },
        )
        logger.lifecycle(
            "Снимок артборда: модулей ${result.modules}, кадров ${result.frames}, упало ${result.failed}\n" +
                "  ${outputDir.get().asFile}\n" +
                "  Snapbug Flow → Инспектор → «Артборд» → «Импортировать снимок» → этот каталог.",
        )
    }
}

class MergeResult(val modules: Int, val frames: Int, val failed: Int)

/** Склейка отдельно от задачи — чтобы проверять её тестом без Gradle. */
fun mergeSnapshot(
    moduleDirs: List<File>,
    out: File,
    commit: String,
    platform: String,
    generatedAt: String,
    includedSnapshots: Map<String, File> = emptyMap(),
): MergeResult {
    out.deleteRecursively()
    File(out, "frames").mkdirs()
    val frames = mutableListOf<Map<String, Any?>>()
    var failed = 0
    var modules = moduleDirs.size
    val seen = HashSet<String>()
    fun add(frame: Map<String, Any?>, source: File?, image: String?) {
        val id = frame["id"] as String
        if (!seen.add(id)) throw GradleException("snapbugArtboard: кадр «$id» встречается в двух модулях")
        val copy = LinkedHashMap(frame)
        if (source != null && image != null) {
            val target = File(out, image)
            target.parentFile.mkdirs()
            source.copyTo(target, overwrite = true)
            copy["image"] = image
        }
        if (frame["status"] == "failed") failed++
        frames += copy
    }
    for ((build, dir) in includedSnapshots.toSortedMap()) {
        val manifestFile = File(dir, "manifest.json")
        if (!manifestFile.isFile) throw GradleException("snapbugArtboard: у сборки «$build» нет снимка $manifestFile")
        @Suppress("UNCHECKED_CAST")
        val manifest = JsonSlurper().parse(manifestFile) as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val included = manifest["frames"] as List<Map<String, Any?>>
        // Snapshots of plugin 1.0.0 carry no module count: then a module is a frames/<module>/ directory.
        modules += (manifest["modules"] as Number?)?.toInt()
            ?: included.mapNotNull { (it["image"] as String?)?.substringBeforeLast('/') }.toSet().size
        for (frame in included) {
            val image = frame["image"] as String?
            add(frame, image?.let { File(dir, it) }, image?.let { "frames/$build/${it.removePrefix("frames/")}" })
        }
    }
    for (dir in moduleDirs) {
        @Suppress("UNCHECKED_CAST")
        val fragment = JsonSlurper().parse(File(dir, "frames.json")) as Map<String, Any?>
        val module = fragment["module"] as String
        val slug = module.trim(':').replace(':', '-').ifEmpty { "root" }
        @Suppress("UNCHECKED_CAST")
        for (frame in fragment["frames"] as List<Map<String, Any?>>) {
            val image = frame["image"] as String?
            val source = image?.let { File(dir, it) }
            add(frame, source, source?.let { "frames/$slug/${it.name}" })
        }
    }
    val manifest = linkedMapOf(
        "schemaVersion" to 1,
        "platform" to platform,
        "commit" to commit,
        "generatedAt" to generatedAt,
        "modules" to modules,
        "frames" to frames,
    )
    File(out, "manifest.json").writeText(JsonOutput.prettyPrint(JsonOutput.toJson(manifest)) + "\n")
    return MergeResult(modules, frames.size, failed)
}
