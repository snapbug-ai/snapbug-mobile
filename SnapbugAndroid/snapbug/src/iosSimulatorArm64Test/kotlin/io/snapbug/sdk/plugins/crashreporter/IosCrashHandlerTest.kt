@file:OptIn(ExperimentalNativeApi::class)

package io.snapbug.sdk.plugins.crashreporter

import io.snapbug.sdk.SnapbugContext
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.getUnhandledExceptionHook
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class IosCrashHandlerTest {

    @Test
    fun installsTheKotlinHookOnceEvenWhenThePluginIsInstalledTwice() {
        val install: ((CrashInfo) -> Unit) -> Unit = { setupUncaughtExceptionHandler(SnapbugContext(), it) }

        CrashHandlerInstallation.install(install) {}
        CrashHandlerInstallation.install(install) {}

        // The hook the runtime calls for an unhandled Kotlin exception is ours; had the second
        // install gone through, "previous" would be ourselves and a crash would loop.
        assertSame(snapbugKotlinHook, getUnhandledExceptionHook())
    }

    @Test
    fun environmentDescribesTheSimulator() {
        val environment = crashEnvironment(SnapbugContext())

        assertTrue(environment.osVersion.orEmpty().startsWith("iOS"), environment.osVersion)
        assertTrue(assertNotNull(environment.deviceModel).isNotBlank())
    }

    @Test
    fun crashFileRoundTripsOnDisk() {
        val io = IosCrashFileIo()
        io.writeAtomically("roundtrip-test.json", "{}")
        try {
            assertEquals("{}", io.read("roundtrip-test.json"))
            assertTrue("roundtrip-test.json" in io.list())
        } finally {
            io.delete("roundtrip-test.json")
        }
    }
}
