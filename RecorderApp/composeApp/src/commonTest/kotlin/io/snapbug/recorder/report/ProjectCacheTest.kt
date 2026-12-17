package io.snapbug.recorder.report

import io.snapbug.recorder.platform.ProjectCacheStore
import io.snapbug.sdk.debugfeedback.flow.ProjectRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectCacheTest {
    private class MemoryStore(var value: String? = null) : ProjectCacheStore {
        var writes = 0
        override fun read(): String? = value
        override fun write(value: String) {
            this.value = value
            writes++
        }
    }

    private val list = listOf(ProjectRef("p1", "Shop"), ProjectRef("p2", "Wallet"))

    @Test
    fun encodeDecodeRoundTrip() {
        val cache = CachedProjects("123456", list)
        assertEquals(cache, decodeCache(encodeCache(cache)))
    }

    @Test
    fun unreadableOrMissingReadsAsEmpty() {
        assertTrue(decodeCache(null).projects.isEmpty())
        assertTrue(decodeCache("").projects.isEmpty())
        assertTrue(decodeCache("not json").projects.isEmpty())
    }

    @Test
    fun aBareListFromBeforeRoomsReadsWithAnUnknownRoom() {
        val old = decodeCache("""[{"id":"p1","name":"Shop"},{"id":"p2","name":"Wallet"}]""")
        assertEquals(list, old.projects)
        assertNull(old.room)
    }

    @Test
    fun updatePersistsAndSurvivesReload() {
        val store = MemoryStore()
        val cache = ProjectCache(store)
        assertTrue(cache.projects.value.isEmpty())
        cache.update(list)
        assertEquals(list, cache.projects.value)
        assertEquals(list, ProjectCache(store).projects.value)
    }

    @Test
    fun sameListIsNotRewritten() {
        val store = MemoryStore()
        val cache = ProjectCache(store)
        cache.update(list)
        cache.update(list.toList())
        assertEquals(1, store.writes)
    }

    @Test
    fun theSameRoomKeepsTheList_anotherRoomDropsItUntilItsDesktopAnswers() {
        val store = MemoryStore()
        val cache = ProjectCache(store)
        cache.bindRoom("111111")
        cache.update(list)

        cache.bindRoom("111111")
        assertEquals(list, cache.projects.value, "offline sends to the same room keep the list")

        cache.bindRoom("222222")
        assertTrue(cache.projects.value.isEmpty(), "another desktop: no list until it answers")
        assertTrue(ProjectCache(store).projects.value.isEmpty(), "the drop is persisted")

        val other = listOf(ProjectRef("q1", "Other"))
        cache.update(other)
        assertEquals(other, ProjectCache(store).projects.value)
    }

    @Test
    fun aListOfUnknownRoomIsAdoptedByTheFirstPairing_aLaterRoomStillDropsIt() {
        val store = MemoryStore("""[{"id":"p1","name":"Shop"}]""")
        val cache = ProjectCache(store)
        assertEquals(1, cache.projects.value.size, "offered offline until a room is known")

        cache.bindRoom("111111")
        assertEquals(1, cache.projects.value.size, "the same desktop is not made to look empty")
        assertEquals(CachedProjects("111111", listOf(ProjectRef("p1", "Shop"))), decodeCache(store.value), "adopted and persisted")

        cache.bindRoom("222222")
        assertTrue(cache.projects.value.isEmpty())
    }

    @Test
    fun aListReceivedBeforeTheFirstBindIsAdoptedToo() {
        val store = MemoryStore()
        val cache = ProjectCache(store)
        cache.update(list)
        cache.bindRoom("111111")
        assertEquals(list, cache.projects.value)
    }

    @Test
    fun aPickFromAnotherRoomsListIsNotOfferedAnyMore() {
        val cache = ProjectCache(MemoryStore())
        cache.bindRoom("111111")
        cache.update(list)
        assertEquals(list[1], cache.stillOffered(list[1]))
        assertNull(cache.stillOffered(null))

        cache.bindRoom("222222")
        assertNull(cache.stillOffered(list[1]), "re-paired: the old room's pick is dropped")
        cache.update(listOf(ProjectRef("q1", "Other")))
        assertNull(cache.stillOffered(list[1]))
    }

    @Test
    fun aBlankNameReadsAsTheId() {
        assertEquals("Shop", ProjectRef("p1", "Shop").label)
        assertEquals("p1", ProjectRef("p1", " ").label)
    }
}
