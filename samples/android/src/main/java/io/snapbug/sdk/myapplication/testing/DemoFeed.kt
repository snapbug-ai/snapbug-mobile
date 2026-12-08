package io.snapbug.sdk.myapplication.testing

import android.content.Context
import android.util.Log
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.okhttp.SnapbugOkhttpInterceptor
import io.snapbug.sdk.plugins.analytics.analytics
import io.snapbug.sdk.plugins.analytics.model.AnalyticsEvent
import io.snapbug.sdk.plugins.analytics.model.analyticsProperty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.random.Random

/**
 * Background demo-data generator: keeps every inspector tab alive without any
 * manual clicking. Round-robins over logs, analytics, network (+images),
 * database inserts, prefs and file writes with a 3-10s jitter between actions.
 * Toggled from the "Demo mode" switch in MainActivity; state feeds the
 * "Demo feed" dashboard section.
 */
class DemoFeed(
    private val context: Context,
    private val scope: CoroutineScope,
) {

    data class State(
        val ticks: Int = 0,
        val lastAction: String = "idle",
        val running: Boolean = false,
    )

    companion object {
        /** Observed by the "Demo feed" dashboard section (InitializeDashboard). */
        val state = MutableStateFlow(State())

        private const val TAG = "DemoFeed"
        private const val DEMO_FILES = 5
    }

    private val sampleActions = SampleActions(context, scope)
    private var job: Job? = null

    private val client by lazy {
        OkHttpClient.Builder()
            .addInterceptor(
                SnapbugOkhttpInterceptor(
                    isImage = { it.request.url.toString().contains("picsum") },
                ),
            )
            .build()
    }

    private val logPool = listOf(
        { Log.v(TAG, "verbose: cache warmed, ${Random.nextInt(10, 200)} entries") },
        { Log.d(TAG, "debug: refresh scheduled in ${Random.nextInt(1, 30)}s") },
        { Log.i(TAG, "info: user session active for ${Random.nextInt(1, 120)} min") },
        { Log.w(TAG, "warn: response took ${Random.nextInt(300, 2500)}ms, above budget") },
        { Log.e(TAG, "error: retry ${Random.nextInt(1, 4)}/3 for sync job") },
    )

    private val analyticsPool = listOf(
        "screen_view" to listOf("screen" analyticsProperty "ProductList"),
        "product_impression" to listOf(
            "product_id" analyticsProperty Random.nextInt(1, 9).toString(),
            "position" analyticsProperty Random.nextInt(0, 20).toString(),
        ),
        "add_to_cart" to listOf(
            "product_id" analyticsProperty Random.nextInt(1, 9).toString(),
            "price" analyticsProperty "$${Random.nextInt(10, 200)}.99",
        ),
        "search" to listOf("query" analyticsProperty listOf("shoes", "headphones", "coffee", "lamp").random()),
        "checkout_step" to listOf("step" analyticsProperty Random.nextInt(1, 4).toString()),
    )

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            var tick = 0
            state.update { it.copy(running = true, lastAction = "started") }
            while (isActive) {
                val action = runAction(tick)
                tick++
                state.update { it.copy(ticks = tick, lastAction = action) }
                delay(Random.nextLong(3_000, 10_000))
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        state.update { it.copy(running = false, lastAction = "stopped") }
    }

    private suspend fun runAction(tick: Int): String {
        return try {
            when (tick % 8) {
                0 -> { logPool.random().invoke(); "log line" }
                1 -> { sendAnalytics(); "analytics event" }
                2 -> { httpGet(); "HTTP GET" }
                3 -> { fetchImage(); "image fetch" }
                4 -> { httpPost(); "HTTP POST" }
                5 -> { writePrefs(tick); "prefs write" }
                6 -> { writeDemoFile(tick); "file write" }
                else -> {
                    if (tick % 16 == 7) { sampleActions.insertDog(); "DB insert" }
                    else { logPool.random().invoke(); "log line" }
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "demo action failed: ${t.message}")
            "failed: ${t.message}"
        }
    }

    private fun sendAnalytics() {
        val (event, properties) = analyticsPool.random()
        Snapbug.analytics("firebase").logEvents(
            AnalyticsEvent(eventName = event, properties = properties.toTypedArray()),
        )
    }

    private fun httpGet() {
        enqueue(
            Request.Builder()
                .url("https://jsonplaceholder.typicode.com/todos/${Random.nextInt(1, 50)}")
                .build(),
        )
    }

    private fun httpPost() {
        val body = JSONObject()
            .put("event", "demo-feed")
            .put("tick", System.currentTimeMillis())
            .toString()
            .toRequestBody("application/json".toMediaType())
        enqueue(
            Request.Builder()
                .url("https://jsonplaceholder.typicode.com/posts")
                .post(body)
                .build(),
        )
    }

    private fun fetchImage() {
        enqueue(
            Request.Builder()
                .url("https://picsum.photos/id/${Random.nextInt(1, 100)}/300/200")
                .build(),
        )
    }

    private fun enqueue(request: Request) {
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit
            override fun onResponse(call: Call, response: Response) {
                response.close()
            }
        })
    }

    private suspend fun writePrefs(tick: Int) = withContext(Dispatchers.IO) {
        context.getSharedPreferences("demo_prefs", Context.MODE_PRIVATE).edit()
            .putInt("demo_tick", tick)
            .putLong("demo_last_write_ms", System.currentTimeMillis())
            .putString("demo_last_action", "prefs write")
            .apply()
    }

    private suspend fun writeDemoFile(tick: Int) = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "demo").apply { mkdirs() }
        val file = File(dir, "demo-log-${tick % DEMO_FILES}.json")
        file.writeText(
            JSONObject()
                .put("tick", tick)
                .put("writtenAtMs", System.currentTimeMillis())
                .put("message", "rotating demo payload for the Files tab")
                .toString(2),
        )
    }
}
