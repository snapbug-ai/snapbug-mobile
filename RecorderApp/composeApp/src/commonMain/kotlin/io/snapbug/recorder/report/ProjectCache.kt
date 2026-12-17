package io.snapbug.recorder.report

import io.snapbug.recorder.platform.ProjectCacheStore
import io.snapbug.sdk.debugfeedback.flow.ProjectRef
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * The desktop's project list as last received, kept across launches so the send screens can offer
 * a project even before (or without) a connection. Refreshed on every connect; empty means the
 * picker stays hidden.
 *
 * The list belongs to the room (desktop) it came from: pairing with another room ([bindRoom])
 * drops it until that desktop answers, so a desktop that never answers `projectList` (an older
 * one) shows no picker instead of another desktop's projects. Offline sends to the same room keep it.
 */
class ProjectCache(private val store: ProjectCacheStore) {
    private val initial = decodeCache(store.read())
    private var room: String? = initial.room
    private val _projects = MutableStateFlow(initial.projects)

    val projects: StateFlow<List<ProjectRef>> = _projects.asStateFlow()

    /**
     * The recorder is paired with [roomCode]: a list from any other room is dropped. A list of an
     * unknown room (stored before rooms were tracked, or received before the first bind) is
     * adopted by the first bound room: it most likely came from the same desktop, and the next
     * reply replaces it anyway.
     */
    fun bindRoom(roomCode: String) {
        if (roomCode == room) return
        val adopt = room == null
        room = roomCode
        if (!adopt) _projects.value = emptyList()
        store.write(encodeCache(CachedProjects(room, _projects.value)))
    }

    /**
     * [picked] if it is still on the list of the bound room, else `null`. A pick made from another
     * desktop's list (the recorder re-paired since) must not travel with a report to this one: the
     * id means nothing here, and an older desktop rejects the whole report for it.
     */
    fun stillOffered(picked: ProjectRef?): ProjectRef? = picked?.takeIf { p -> _projects.value.any { it.id == p.id } }

    /** Replaces the cached list with a fresh reply from the desktop of the bound room and persists it. */
    fun update(projects: List<ProjectRef>) {
        if (projects == _projects.value) return
        _projects.value = projects
        store.write(encodeCache(CachedProjects(room, projects)))
    }
}

/** What is persisted: the list and the room it came from (`null` = unknown, written before rooms were tracked). */
@Serializable
internal data class CachedProjects(val room: String? = null, val projects: List<ProjectRef> = emptyList())

private val json = Json { ignoreUnknownKeys = true }
private val listSerializer = ListSerializer(ProjectRef.serializer())

internal fun encodeCache(cache: CachedProjects): String = json.encodeToString(CachedProjects.serializer(), cache)

/** A bare list (the format before rooms were tracked) reads with an unknown room; anything unreadable as empty. */
internal fun decodeCache(raw: String?): CachedProjects {
    if (raw.isNullOrBlank()) return CachedProjects()
    return runCatching { json.decodeFromString(CachedProjects.serializer(), raw) }
        .recoverCatching { CachedProjects(projects = json.decodeFromString(listSerializer, raw)) }
        .getOrDefault(CachedProjects())
}
