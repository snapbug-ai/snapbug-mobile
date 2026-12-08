package io.snapbug.sdk.plugins.crashreporter

import io.snapbug.sdk.plugins.crashreporter.model.CrashReportDataModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CrashFileStoreTest {

    private class InMemoryCrashFileIo : CrashFileIo {
        val files = linkedMapOf<String, String>()
        var atomicWrites = 0
        /** Names whose read throws, like a protected file or an I/O error. */
        val throwingReads = mutableSetOf<String>()
        /** Names whose read returns null, which is how iOS reports a file it cannot open. */
        val nullReads = mutableSetOf<String>()

        override fun list(): List<String> = files.keys.toList()
        override fun read(name: String): String? {
            if (name in throwingReads) error("EACCES")
            if (name in nullReads) return null
            return files[name]
        }
        override fun writeAtomically(name: String, text: String) {
            atomicWrites++
            files[name] = text
        }
        override fun delete(name: String) {
            files.remove(name)
        }
    }

    private fun crash(id: String) = CrashReportDataModel(
        crashId = id,
        timestamp = 1L,
        exceptionType = "IllegalStateException",
        exceptionMessage = "boom",
        stackTrace = "at Foo.bar",
        threadName = "main",
        appVersion = "1.2.0 (42)",
    )

    @Test
    fun savedCrashIsLoadedBackWithItsContext() {
        val io = InMemoryCrashFileIo()
        val store = CrashFileStore(io)

        store.saveCrash(crash("a"))

        assertEquals(listOf(crash("a")), store.loadPendingCrashes())
        assertEquals(1, io.atomicWrites)
    }

    @Test
    fun corruptFileIsDeletedInsteadOfFailingEveryLaunch() {
        val io = InMemoryCrashFileIo()
        io.files["half.json"] = "{\"crashId\":\"half\",\"timest"
        val store = CrashFileStore(io)
        store.saveCrash(crash("ok"))

        assertEquals(listOf("ok"), store.loadPendingCrashes().map { it.crashId })
        assertFalse("half.json" in io.files)
    }

    @Test
    fun crashThatCannotBeReadRightNowIsKeptForTheNextConnection() {
        // e.g. iOS launched the app in the background before the first unlock after a reboot:
        // Documents is still protected, the read fails, but the crash itself is fine.
        val io = InMemoryCrashFileIo()
        val store = CrashFileStore(io)
        store.saveCrash(crash("locked"))
        store.saveCrash(crash("nulled"))
        io.throwingReads += "locked.json"
        io.nullReads += "nulled.json"

        assertTrue(store.loadPendingCrashes().isEmpty())
        assertTrue("locked.json" in io.files)
        assertTrue("nulled.json" in io.files)

        io.throwingReads.clear()
        io.nullReads.clear()
        assertEquals(setOf("locked", "nulled"), store.loadPendingCrashes().map { it.crashId }.toSet())
    }

    @Test
    fun foreignFilesAreIgnoredAndKept() {
        val io = InMemoryCrashFileIo()
        io.files["notes.txt"] = "not a crash"
        // A crash being written right now by the crashing thread: it must survive a listing.
        io.files["c.json.tmp"] = "{\"crashId\":\"c\""
        val store = CrashFileStore(io)

        assertTrue(store.loadPendingCrashes().isEmpty())
        assertTrue("notes.txt" in io.files)
        assertTrue("c.json.tmp" in io.files)
    }

    @Test
    fun deleteRemovesOnlyThatCrash() {
        val io = InMemoryCrashFileIo()
        val store = CrashFileStore(io)
        store.saveCrash(crash("a"))
        store.saveCrash(crash("b"))

        store.deleteCrash("a")

        assertEquals(listOf("b"), store.loadPendingCrashes().map { it.crashId })
    }

    @Test
    fun crashWrittenByAnOlderSdkWithoutContextStillLoads() {
        val io = InMemoryCrashFileIo()
        io.files["old.json"] =
            """{"crashId":"old","timestamp":5,"exceptionType":"E","exceptionMessage":"m","stackTrace":"s"}"""

        val loaded = CrashFileStore(io).loadPendingCrashes().single()

        assertEquals("old", loaded.crashId)
        assertEquals(null, loaded.appVersion)
    }
}
