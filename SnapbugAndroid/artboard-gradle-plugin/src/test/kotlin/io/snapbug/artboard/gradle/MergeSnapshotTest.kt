package io.snapbug.artboard.gradle

import groovy.json.JsonSlurper
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MergeSnapshotTest {
    private fun module(root: File, path: String, vararg frames: String): File {
        val dir = File(root, path.trim(':').replace(':', '/')).apply { mkdirs() }
        File(dir, "frames").mkdirs()
        val items = frames.joinToString(",") { id ->
            File(dir, "frames/$id.png").writeBytes(byteArrayOf(1, 2, 3))
            """{"id":"$id","screen":null,"state":"s","status":"ok","image":"frames/$id.png"}"""
        }
        val failed = """{"id":"${path.trim(':')}-broken","screen":"X","state":"s","status":"failed","error":"boom"}"""
        File(dir, "frames.json").writeText("""{"module":"$path","frames":[$items,$failed]}""")
        return dir
    }

    @Test
    fun `модули склеиваются в один снимок, картинки по каталогам модулей`() {
        val tmp = Files.createTempDirectory("merge").toFile()
        val out = File(tmp, "snapshot")
        val result = mergeSnapshot(
            listOf(module(tmp, ":ui:auth", "a1", "a2"), module(tmp, ":ui:clients", "c1")),
            out, commit = "abc1234", platform = "android", generatedAt = "2026-12-13T00:00:00Z",
        )
        assertEquals(2, result.modules)
        assertEquals(5, result.frames)
        assertEquals(2, result.failed)

        @Suppress("UNCHECKED_CAST")
        val manifest = JsonSlurper().parse(File(out, "manifest.json")) as Map<String, Any?>
        assertEquals(1, manifest["schemaVersion"])
        assertEquals(2, manifest["modules"])
        assertEquals("abc1234", manifest["commit"])
        @Suppress("UNCHECKED_CAST")
        val images = (manifest["frames"] as List<Map<String, Any?>>).mapNotNull { it["image"] as String? }
        assertEquals(listOf("frames/ui-auth/a1.png", "frames/ui-auth/a2.png", "frames/ui-clients/c1.png"), images)
        assertTrue(images.all { File(out, it).isFile })
    }

    @Test
    fun `included build snapshot is merged under frames of its build`() {
        val tmp = Files.createTempDirectory("merge").toFile()
        val frontend = File(tmp, "frontend-snapshot")
        mergeSnapshot(listOf(module(tmp, ":app", "f1")), frontend, "abc1234", "android", "2026-12-14T00:00:00Z")

        val out = File(tmp, "snapshot")
        val result = mergeSnapshot(
            listOf(module(tmp, ":ui:root", "r1")),
            out, "abc1234", "android", "2026-12-14T00:00:00Z",
            includedSnapshots = mapOf("frontend" to frontend),
        )
        assertEquals(2, result.modules)
        assertEquals(4, result.frames)
        assertEquals(2, result.failed)
        @Suppress("UNCHECKED_CAST")
        val images = ((JsonSlurper().parse(File(out, "manifest.json")) as Map<String, Any?>)["frames"] as List<Map<String, Any?>>)
            .mapNotNull { it["image"] as String? }
        assertEquals(listOf("frames/frontend/app/f1.png", "frames/ui-root/r1.png"), images)
        assertTrue(images.all { File(out, it).isFile })
    }

    @Test
    fun `included build without a snapshot fails the merge`() {
        val tmp = Files.createTempDirectory("merge").toFile()
        assertFailsWith<org.gradle.api.GradleException> {
            mergeSnapshot(emptyList(), File(tmp, "out"), "abc1234", "android", "t", mapOf("frontend" to File(tmp, "none")))
        }
    }

    @Test
    fun `повтор id между модулями — ошибка, а не тихая перезапись`() {
        val tmp = Files.createTempDirectory("merge").toFile()
        assertFailsWith<org.gradle.api.GradleException> {
            mergeSnapshot(
                listOf(module(tmp, ":a", "same"), module(tmp, ":b", "same")),
                File(tmp, "out"), "abc1234", "android", "2026-12-13T00:00:00Z",
            )
        }
    }

    @Test
    fun `нативная Skia под ОС и процессор`() {
        assertEquals("macos-arm64", SnapbugArtboardPlugin.hostPlatform("Mac OS X", "aarch64"))
        assertEquals("linux-x64", SnapbugArtboardPlugin.hostPlatform("Linux", "amd64"))
        assertEquals("windows-x64", SnapbugArtboardPlugin.hostPlatform("Windows 11", "amd64"))
    }
}
