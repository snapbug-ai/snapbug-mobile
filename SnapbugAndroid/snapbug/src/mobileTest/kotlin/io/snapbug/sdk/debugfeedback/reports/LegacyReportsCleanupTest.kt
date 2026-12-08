package io.snapbug.sdk.debugfeedback.reports

import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LegacyReportsCleanupTest {
    private val root = newTempDir()
    private val noLinks: (Path) -> Boolean = { false }

    @BeforeTest fun reset() = LegacyReportsCleanup.resetForTest()

    @AfterTest fun cleanup() {
        LegacyReportsCleanup.resetForTest()
        root.deleteRecursively()
    }

    private fun exists(path: Path) = SystemFileSystem.exists(path)

    private fun legacyIndexedDir(indexJson: String): Path {
        val dir = Path(root, "bug_reports")
        SystemFileSystem.createDirectories(dir)
        Path(dir, "index.json").writeBytes(indexJson.encodeToByteArray())
        return dir
    }

    // ── WholeDir ────────────────────────────────────────────────────────

    @Test
    fun `deleteTree removes a nested legacy reports dir entirely`() {
        val legacy = Path(root, "snapbug_issues")
        SystemFileSystem.createDirectories(Path(legacy, "nested"))
        Path(legacy, "index.json").writeBytes("[]".encodeToByteArray())
        Path(legacy, "nested", "shot.jpg").writeBytes(byteArrayOf(1, 2, 3))

        val deleted = LegacyReportsCleanup.deleteTree(SystemFileSystem, legacy, noLinks)

        // index.json + nested/shot.jpg + nested + сам каталог
        assertEquals(4, deleted)
        assertFalse(exists(legacy))
        assertTrue(exists(root), "соседние каталоги не трогаются")
    }

    @Test
    fun `deleteTree on a missing dir deletes nothing`() {
        assertEquals(0, LegacyReportsCleanup.deleteTree(SystemFileSystem, Path(root, "absent"), noLinks))
    }

    @Test
    fun `deleteTree does not descend into a symlinked dir`() {
        val link = Path(root, "link")
        SystemFileSystem.createDirectories(link)
        val inside = Path(link, "keep.txt").also { it.writeBytes(byteArrayOf(1)) }
        // Каталог выдаётся за ссылку: спуска быть не должно, содержимое цели цело.
        // Сам «ссылочный» каталог непустой, поэтому его удаление падает — это и есть проверка,
        // что в него не спускались.
        runCatching { LegacyReportsCleanup.deleteTree(SystemFileSystem, link) { it == link } }
        assertTrue(exists(inside))
    }

    // ── IndexedStore ────────────────────────────────────────────────────

    @Test
    fun `foreign dir without index is left untouched`() {
        val dir = Path(root, "bug_reports")
        SystemFileSystem.createDirectories(dir)
        val foreign = Path(dir, "host.txt").also { it.writeBytes(byteArrayOf(1)) }

        assertEquals(0, LegacyReportsCleanup.deleteIndexedStore(SystemFileSystem, dir, noLinks))
        assertTrue(exists(foreign))
        assertTrue(exists(dir))
    }

    @Test
    fun `index of a foreign schema is left untouched`() {
        val dir = legacyIndexedDir("""{"version":1,"items":["a.jpg"]}""")
        val file = Path(dir, "a.jpg").also { it.writeBytes(byteArrayOf(1)) }

        assertEquals(0, LegacyReportsCleanup.deleteIndexedStore(SystemFileSystem, dir, noLinks))
        assertTrue(exists(file))
        assertTrue(exists(Path(dir, "index.json")))
    }

    @Test
    fun `only indexed files and the index are removed and a foreign file keeps the dir`() {
        val dir = legacyIndexedDir(
            """[{"id":"r1","type":"SCREENSHOT","createdAt":1,"imageFileName":"r1.jpg","thumbnailFileName":"r1_thumb.jpg","sentToDesktop":true}]""",
        )
        val image = Path(dir, "r1.jpg").also { it.writeBytes(byteArrayOf(1)) }
        val thumb = Path(dir, "r1_thumb.jpg").also { it.writeBytes(byteArrayOf(2)) }
        val foreign = Path(dir, "host.txt").also { it.writeBytes(byteArrayOf(3)) }

        val deleted = LegacyReportsCleanup.deleteIndexedStore(SystemFileSystem, dir, noLinks)

        assertEquals(3, deleted)
        assertFalse(exists(image))
        assertFalse(exists(thumb))
        assertFalse(exists(Path(dir, "index.json")))
        assertTrue(exists(foreign))
        assertTrue(exists(dir))
    }

    @Test
    fun `emptied indexed store removes the dir itself`() {
        val dir = legacyIndexedDir("""[{"id":"r1","type":"VIDEO","createdAt":1,"videoFileName":"r1.mp4"}]""")
        Path(dir, "r1.mp4").writeBytes(byteArrayOf(1))

        assertEquals(3, LegacyReportsCleanup.deleteIndexedStore(SystemFileSystem, dir, noLinks))
        assertFalse(exists(dir))
    }

    @Test
    fun `index entry escaping the dir is ignored`() {
        val outside = Path(root, "x").also { it.writeBytes(byteArrayOf(1)) }
        val dir = legacyIndexedDir("""[{"id":"r1","type":"SCREENSHOT","createdAt":1,"imageFileName":"../x"}]""")

        LegacyReportsCleanup.deleteIndexedStore(SystemFileSystem, dir, noLinks)

        assertTrue(exists(outside))
    }

    // ── runOnce ─────────────────────────────────────────────────────────

    @Test
    fun `runOnce cleans only once per process`() = runTest {
        val first = Path(root, "first").also { SystemFileSystem.createDirectories(it) }
        val second = Path(root, "second").also { SystemFileSystem.createDirectories(it) }

        LegacyReportsCleanup.runOnce(this, location = { LegacyReportsLocation.WholeDir(first) }, isLink = noLinks)
        advanceUntilIdle()
        LegacyReportsCleanup.runOnce(this, location = { LegacyReportsLocation.WholeDir(second) }, isLink = noLinks)
        advanceUntilIdle()

        assertFalse(exists(first))
        assertTrue(exists(second), "второй вызов в том же процессе ничего не делает")
    }

    @Test
    fun `runOnce with unknown path does not spend the attempt`() = runTest {
        val dir = Path(root, "later").also { SystemFileSystem.createDirectories(it) }

        LegacyReportsCleanup.runOnce(this, location = { null }, isLink = noLinks)
        advanceUntilIdle()
        LegacyReportsCleanup.runOnce(this, location = { LegacyReportsLocation.WholeDir(dir) }, isLink = noLinks)
        advanceUntilIdle()

        assertFalse(exists(dir))
    }

    @Test
    fun `runOnce swallows cleanup errors`() = runTest {
        val dir = Path(root, "boom").also { SystemFileSystem.createDirectories(it) }

        LegacyReportsCleanup.runOnce(
            this,
            location = { LegacyReportsLocation.WholeDir(dir) },
            isLink = { throw IllegalStateException("disk error") },
        )
        advanceUntilIdle()

        assertTrue(exists(dir))
    }
}
