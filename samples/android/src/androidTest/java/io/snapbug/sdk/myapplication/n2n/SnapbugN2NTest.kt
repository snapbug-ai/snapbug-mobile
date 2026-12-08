package io.snapbug.sdk.myapplication.n2n

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.snapbug.sdk.Protocol
import io.snapbug.sdk.myapplication.MainActivity
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SnapbugN2NTest {
    companion object {
        private const val PACKAGE_NAME = "io.snapbug.sdk.myapplication"
    }

    private val testApi = SnapbugTestApi()

    @Before
    fun setUp() {
        testApi.reset()
    }

    @Test
    fun okhttpEventReachesDesktopHarness() {
        withLaunchedActivity { it.triggerN2NOkHttp() }

        val result = testApi.waitForMessage(
            plugin = Protocol.FromDevice.Network.Plugin,
            method = Protocol.FromDevice.Network.Method.LogNetworkCallRequest,
            bodyContains = "jsonplaceholder.typicode.com/todos/1",
            packageName = PACKAGE_NAME,
        )

        assertTrue("Expected network event for okhttp action", result.matched)
        assertNotNull("Expected message body in test response", result.body)
        assertTrue(result.body!!.contains("jsonplaceholder.typicode.com/todos/1"))
    }

    @Test
    fun ktorEventReachesDesktopHarness() {
        withLaunchedActivity { it.triggerN2NKtor() }

        val result = testApi.waitForMessage(
            plugin = Protocol.FromDevice.Network.Plugin,
            method = Protocol.FromDevice.Network.Method.LogNetworkCallRequest,
            bodyContains = "jsonplaceholder.typicode.com/posts",
            packageName = PACKAGE_NAME,
        )

        assertTrue("Expected network event for ktor action", result.matched)
        assertNotNull("Expected message body in test response", result.body)
        assertTrue(result.body!!.contains("jsonplaceholder.typicode.com/posts"))
    }

    @Test
    fun analyticsEventReachesDesktopHarness() {
        withLaunchedActivity { it.triggerN2NAnalytics() }

        val result = testApi.waitForMessage(
            plugin = Protocol.FromDevice.Analytics.Plugin,
            method = Protocol.FromDevice.Analytics.Method.AddItems,
            bodyContains = "clicked user",
            packageName = PACKAGE_NAME,
        )

        assertTrue("Expected analytics event for analytics action", result.matched)
        assertNotNull("Expected message body in test response", result.body)
        assertTrue(result.body!!.contains("clicked user"))
    }

    @Test
    fun databaseEventReachesDesktopHarness() {
        withLaunchedActivity { it.triggerN2NRoomInsert() }

        val result = testApi.waitForMessage(
            plugin = Protocol.FromDevice.Database.Plugin,
            method = Protocol.FromDevice.Database.Method.LogQuery,
            bodyContains = "Snapbug N2N",
            packageName = PACKAGE_NAME,
        )

        assertTrue("Expected database event for room insert action", result.matched)
        assertNotNull("Expected message body in test response", result.body)
        assertTrue(result.body!!.contains("Snapbug N2N"))
    }

    private fun withLaunchedActivity(block: (MainActivity) -> Unit) {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            Thread.sleep(2_000)
            scenario.onActivity(block)
            Thread.sleep(500)
        }
    }
}
