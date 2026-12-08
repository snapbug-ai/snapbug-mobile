package io.snapbug.sdk.lite

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * `snapbug-lite/build.gradle.kts` must expose every `api(project(":X"))` dependency that
 * `snapbug-all-no-op/build.gradle.kts` exposes (minus `:snapbug-all-no-op` itself, which never
 * appears in either file anyway). A consumer writes `debugImplementation("ai.snapbug:snapbug")`
 * and `releaseImplementation("ai.snapbug:snapbug-lite")` against the SAME app code: anything
 * the real SDK (via its `-no-op` twin, the shape every build variant shares) re-exports as
 * `api` — e.g. `io.snapbug.annotation.*` — must resolve unchanged in a release build too. An
 * `implementation` dependency where the no-op twin has `api` compiles fine inside this module
 * but fails only in a consumer's release build (see the regression this guards against: TASK
 * review finding "4" — `:annotation` was `implementation` here while `api` everywhere else).
 */
class LiteBuildApiParityTest {

    @Test
    fun `every api(project) dependency of snapbug-all-no-op is also api in snapbug-lite`() {
        val root = findRepoDir()
        val noOpGradle = File(root, "snapbug-all-no-op/build.gradle.kts").readText()
        val liteGradle = File(root, "snapbug-lite/build.gradle.kts").readText()

        val noOpApiProjects = apiProjectDeps(noOpGradle) - setOf(":snapbug-all-no-op")
        val liteApiProjects = apiProjectDeps(liteGradle)

        assertTrue(noOpApiProjects.isNotEmpty(), "не удалось распарсить api(project(...)) из snapbug-all-no-op/build.gradle.kts")

        val missing = noOpApiProjects - liteApiProjects
        assertTrue(
            missing.isEmpty(),
            "snapbug-lite must declare these as api(project(...)), exactly like snapbug-all-no-op, " +
                "or app code written against the real SDK would fail to resolve them only in a " +
                "release (snapbug-lite) build: $missing",
        )
    }

    /**
     * `api(project(":x:y"))` → `:x:y`, ignoring `implementation(...)`/`api(libs....)` lines AND
     * commented-out ones (both files keep several modules disabled in `settings.gradle.kts`
     * — `:files-no-op`, `:sharedprefs-no-op`, `:datastores-no-op`, `:tables-no-op` — as `//`
     * lines; those must not count as a real dependency on either side).
     */
    private fun apiProjectDeps(gradleKts: String): Set<String> =
        gradleKts.lineSequence()
            .filterNot { it.trimStart().startsWith("//") }
            .flatMap { Regex("""\bapi\(project\(":([^"]+)"\)\)""").findAll(it) }
            .map { ":" + it.groupValues[1] }
            .toSet()

    /** Поднимается от рабочей директории теста до каталога SnapbugAndroid. */
    private fun findRepoDir(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            if (File(dir, "snapbug-lite").isDirectory &&
                File(dir, "snapbug-all-no-op").isDirectory
            ) {
                return dir
            }
            dir = dir.parentFile
        }
        fail("не нашёл каталог SnapbugAndroid от ${File("").absolutePath}")
    }
}
