package io.snapbug.sdk.plugins.crashreporter

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

class CrashHandlerInstallationTest {

    // Установка — глобальное состояние процесса, а тестовый бинарник общий с плагинами:
    // обработчик мог поставить тест, прошедший раньше.
    @BeforeTest
    fun setUp() {
        CrashHandlerInstallation.resetForTest()
    }

    @AfterTest
    fun tearDown() {
        CrashHandlerInstallation.resetForTest()
    }

    @Test
    fun platformHandlerIsInstalledOnlyOnce() {
        var installs = 0
        val installer: (((CrashInfo) -> Unit)) -> Unit = { installs++ }

        CrashHandlerInstallation.install(installer) {}
        CrashHandlerInstallation.install(installer) {}

        // A second install used to chain the handler into itself: every crash was saved twice
        // on Android, and on iOS the NSException handler called itself until the stack died.
        assertEquals(1, installs)
    }

    @Test
    fun crashGoesToTheLatestSinkOnly() {
        var platformCallback: ((CrashInfo) -> Unit)? = null
        val installer: (((CrashInfo) -> Unit)) -> Unit = { platformCallback = it }
        val first = mutableListOf<CrashInfo>()
        val second = mutableListOf<CrashInfo>()

        CrashHandlerInstallation.install(installer) { first += it }
        CrashHandlerInstallation.install(installer) { second += it }
        platformCallback!!.invoke(CrashInfo(type = "E", message = "m", stackTrace = "s"))

        assertEquals(0, first.size)
        assertEquals(1, second.size)
    }
}
