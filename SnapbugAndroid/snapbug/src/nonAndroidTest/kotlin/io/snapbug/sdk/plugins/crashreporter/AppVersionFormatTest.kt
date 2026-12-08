package io.snapbug.sdk.plugins.crashreporter

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppVersionFormatTest {

    @Test
    fun nameAndBuild() = assertEquals("1.2.0 (42)", formatAppVersion("1.2.0", "42"))

    @Test
    fun missingNameKeepsTheBuildInsteadOfPrintingNull() = assertEquals("42", formatAppVersion(null, "42"))

    @Test
    fun missingBuild() = assertEquals("1.2.0", formatAppVersion("1.2.0", null))

    @Test
    fun blankValuesCountAsMissing() = assertNull(formatAppVersion(" ", ""))
}
