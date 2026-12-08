package io.snapbug.sdk.plugins.debugfeedback

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class InstallProgressParseTest {
    private val json = Json { ignoreUnknownKeys = true }
    @Test fun `parses install progress`() {
        val raw = """{"runId":"install-1","status":"RUNNING","steps":[{"label":"Install Debug","command":"./gradlew x","status":"RUNNING"}],"log":"…","error":null}"""
        val r = json.decodeFromString(InstallRun.serializer(), raw)
        assertEquals("install-1", r.runId)
        assertEquals("RUNNING", r.status)
        assertEquals("Install Debug", r.steps[0].label)
    }

    @Test fun `old body without mode is adb-less and not apk-ready`() {
        val r = json.decodeFromString(InstallRun.serializer(), """{"runId":"r","status":"COMPLETED"}""")
        assertEquals(null, r.mode)
        assertEquals(null, r.apkReady)
    }

    @Test fun `apk mode completed exposes apk`() {
        val raw = """{"runId":"r","status":"COMPLETED","steps":[],"log":"","error":null,"mode":"apk","apk":{"size":42,"sha256":"ab"}}"""
        val r = json.decodeFromString(InstallRun.serializer(), raw)
        assertEquals(InstallApk(42, "ab"), r.apkReady)
    }

    @Test fun `apk mode still running is not apk-ready`() {
        val raw = """{"runId":"r","status":"RUNNING","mode":"apk","apk":{"size":42,"sha256":"ab"}}"""
        assertEquals(null, json.decodeFromString(InstallRun.serializer(), raw).apkReady)
    }
}
