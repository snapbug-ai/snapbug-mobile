package io.snapbug.sdk.myapplication.testing

import android.content.Context
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.myapplication.DummyHttpCaller
import io.snapbug.sdk.myapplication.DummyHttpKtorCaller
import io.snapbug.sdk.myapplication.DummyWebsocketCaller
import io.snapbug.sdk.myapplication.database.DogDatabase
import io.snapbug.sdk.myapplication.database.model.DogEntity
import io.snapbug.sdk.okhttp.SnapbugOkhttpInterceptor
import io.snapbug.sdk.plugins.analytics.analytics
import io.snapbug.sdk.plugins.analytics.model.AnalyticsEvent
import io.snapbug.sdk.plugins.analytics.model.analyticsProperty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

class SampleActions(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val dummyHttpCaller by lazy {
        DummyHttpCaller(
            client = OkHttpClient.Builder()
                .addInterceptor(
                    SnapbugOkhttpInterceptor(
                        isImage = { it.request.url.toString().contains("picsum") },
                    ),
                )
                .build(),
        )
    }

    private val websocketCaller by lazy { DummyWebsocketCaller(client = OkHttpClient()) }
    private var websocketConnected = false

    fun sendOkHttp() {
        dummyHttpCaller.call()
    }

    /** First tap connects (echo server); each following tap sends a frame. */
    fun websocketTest() {
        if (!websocketConnected) {
            websocketCaller.connectToWebsocket()
            websocketConnected = true
        } else {
            websocketCaller.send("hello from sample @${System.currentTimeMillis()}")
        }
    }

    fun sendKtor() {
        DummyHttpKtorCaller.call()
    }

    fun sendAnalytics() {
        Snapbug.analytics("firebase").logEvents(
            AnalyticsEvent(
                eventName = "clicked user",
                "userId" analyticsProperty "1024",
                "username" analyticsProperty "florent",
                "index" analyticsProperty "3",
            ),
            AnalyticsEvent(
                eventName = "opened profile",
                "userId" analyticsProperty "2048",
                "username" analyticsProperty "kevin",
                "age" analyticsProperty "34",
            ),
        )
    }

    fun insertDog() {
        scope.launch {
            DogDatabase.getDatabase(context).dogDao().insertDog(
                DogEntity(
                    id = System.currentTimeMillis(),
                    name = "Snapbug N2N",
                    breed = "Golden Retriever N2N ${System.currentTimeMillis()}",
                    age = 6,
                    pictureUrl = "https://picsum.photos/501/500.jpg",
                ),
            )
        }
    }
}
