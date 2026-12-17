package io.snapbug.sdk.myapplication

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.snapbug.annotation.ReportSheetMode
import io.snapbug.annotation.ReportSheetTheme
import io.snapbug.sdk.OverlayMode
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.database.room.room
import io.snapbug.sdk.start
import io.snapbug.sdk.myapplication.database.DogDatabase
import io.snapbug.sdk.myapplication.database.initializeDatabases
import io.snapbug.sdk.myapplication.database.initializeInMemoryDatabases
import io.snapbug.sdk.myapplication.dashboard.initializeDashboard
import io.snapbug.sdk.myapplication.grpc.GrpcController
import io.snapbug.sdk.myapplication.sharedpreferences.initializeDatastores
import io.snapbug.sdk.myapplication.sharedpreferences.initializeSharedPreferences
import io.snapbug.sdk.myapplication.sharedpreferences.initializeSharedPreferencesAfterInit
import io.snapbug.sdk.myapplication.testing.DemoFeed
import io.snapbug.sdk.myapplication.testing.SampleActions
import androidx.compose.material3.Switch
import androidx.lifecycle.lifecycleScope
import io.snapbug.sdk.myapplication.ui.ImagesListView
import io.snapbug.sdk.myapplication.ui.SampleNavHost
import io.snapbug.sdk.myapplication.ui.theme.MyApplicationTheme
import io.snapbug.sdk.myapplication.ui.theme.snapbugGradientBackground
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var inMemoryDb: DogDatabase
    private lateinit var demoFeed: DemoFeed
    private var currentScreen = mutableStateOf("ProductList")
    private var sampleActions: SampleActions? = null

    private fun isDemoModeEnabled(): Boolean =
        getSharedPreferences("demo_prefs", MODE_PRIVATE).getBoolean("demo_mode", true)

    // "Always show the bubble": by default there is none; shake, the notification and the launcher
    // shortcut open the report sheet, and the bubble shows only while recording.
    private fun isAlwaysBubble(): Boolean =
        getSharedPreferences("demo_prefs", MODE_PRIVATE).getBoolean("always_bubble", false)

    private fun setAlwaysBubble(enabled: Boolean) {
        getSharedPreferences("demo_prefs", MODE_PRIVATE).edit().putBoolean("always_bubble", enabled).apply()
        recreate()
    }

    // Report sheet colors (host theme and accent), to try them out on a device.
    private fun sheetModePref(): String =
        getSharedPreferences("demo_prefs", MODE_PRIVATE).getString("sheet_mode", "dark") ?: "dark"

    private fun sheetAccentPref(): String =
        getSharedPreferences("demo_prefs", MODE_PRIVATE).getString("sheet_accent", "default") ?: "default"

    private fun setSheetPrefs(mode: String = sheetModePref(), accent: String = sheetAccentPref()) {
        getSharedPreferences("demo_prefs", MODE_PRIVATE).edit()
            .putString("sheet_mode", mode).putString("sheet_accent", accent).apply()
        recreate()
    }

    private fun sheetTheme(): ReportSheetTheme {
        val mode = when (sheetModePref()) {
            "light" -> ReportSheetMode.LIGHT
            "system" -> ReportSheetMode.SYSTEM
            else -> ReportSheetMode.DARK
        }
        val accent = SHEET_ACCENTS[sheetAccentPref()]
        return if (accent == null) ReportSheetTheme(mode) else ReportSheetTheme.fromAccent(accent, mode)
    }

    private fun setDemoModeEnabled(enabled: Boolean) {
        getSharedPreferences("demo_prefs", MODE_PRIVATE).edit().putBoolean("demo_mode", enabled).apply()
        if (enabled) demoFeed.start() else demoFeed.stop()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        intent.data?.let {
            Toast.makeText(this, "Opened with: $it", Toast.LENGTH_LONG).show()
        }

        Snapbug.start(this) {
            overlay = OverlayMode.BUBBLE
            crashReporter { catchFatalErrors = true }
            database { room() }
            deeplinks {
                deeplink("snapbug://connect", label = "Connect to inspector") {
                    param("relay")
                    param("room")
                    param("host")
                }
                deeplink("snapbug://product", label = "Open product") {
                    param("id", autoComplete = (1..8).map { it.toString() })
                }
            }
            debugFeedback {
                screenNameProvider = { currentScreen.value }
                appVersion = "1.0"
                alwaysShowBubble = isAlwaysBubble()
                sheetTheme = sheetTheme()
            }
        }

        handleConnectDeepLink(intent)

        initializeDatabases(context = applicationContext)

        inMemoryDb = initializeInMemoryDatabases(applicationContext)

        initializeSharedPreferences(applicationContext)
        initializeSharedPreferencesAfterInit(applicationContext)
        initializeDatastores(applicationContext)
        initializeDashboard(this)

        demoFeed = DemoFeed(applicationContext, lifecycleScope)
        if (isDemoModeEnabled()) demoFeed.start()

        setContent {
            MyApplicationTheme {
                androidx.compose.foundation.layout.Box(modifier = Modifier.fillMaxSize()) {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    val scope = rememberCoroutineScope()
                    val context = LocalContext.current
                    val rememberedSampleActions = remember(context, scope) { SampleActions(context, scope) }
                    sampleActions = rememberedSampleActions

                    Column(
                        Modifier
                            .fillMaxSize()
                            .snapbugGradientBackground()
                            .padding(innerPadding),
                    ) {
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Button(
                                modifier = Modifier.testTag("n2n_okhttp_button"),
                                onClick = { rememberedSampleActions.sendOkHttp() },
                            ) {
                                Text("okhttp test")
                            }
                            Button(
                                modifier = Modifier.testTag("n2n_ktor_button"),
                                onClick = { rememberedSampleActions.sendKtor() },
                            ) {
                                Text("ktor test")
                            }
                            Button(onClick = { GlobalScope.launch { GrpcController.sayHello() } }) {
                                Text("grpc test")
                            }
                            Button(onClick = { throw Throwable("my custom crash") }) {
                                Text("crash")
                            }
                            var showDialog by remember { mutableStateOf(false) }
                            Button(onClick = { showDialog = true }) {
                                Text("show dialog")
                            }
                            if (showDialog) {
                                androidx.compose.material3.AlertDialog(
                                    onDismissRequest = { showDialog = false },
                                    title = { Text("Test Dialog") },
                                    text = { Text("FAB should be visible above this dialog") },
                                    confirmButton = {
                                        androidx.compose.material3.TextButton(onClick = { showDialog = false }) {
                                            Text("OK")
                                        }
                                    },
                                )
                            }
                            Button(
                                modifier = Modifier.testTag("n2n_analytics_button"),
                                onClick = { rememberedSampleActions.sendAnalytics() },
                            ) {
                                Text("send analytics event")
                            }
                            Button(
                                modifier = Modifier.testTag("n2n_room_insert_button"),
                                onClick = { rememberedSampleActions.insertDog() },
                            ) {
                                Text("Insert dog in DB")
                            }
                            Button(onClick = { rememberedSampleActions.websocketTest() }) {
                                Text("websocket test")
                            }
                            var demoMode by remember { mutableStateOf(isDemoModeEnabled()) }
                            androidx.compose.foundation.layout.Row(
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            ) {
                                Text("Demo mode")
                                Switch(
                                    checked = demoMode,
                                    onCheckedChange = {
                                        demoMode = it
                                        setDemoModeEnabled(it)
                                    },
                                )
                            }
                            androidx.compose.foundation.layout.Row(
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            ) {
                                Text("Bubble always on screen")
                                Switch(
                                    checked = isAlwaysBubble(),
                                    onCheckedChange = { setAlwaysBubble(it) },
                                    modifier = Modifier.testTag("always_bubble_switch"),
                                )
                            }
                            SheetThemePicker(
                                mode = sheetModePref(),
                                accent = sheetAccentPref(),
                                onMode = { setSheetPrefs(mode = it) },
                                onAccent = { setSheetPrefs(accent = it) },
                            )
                        }

                        SampleNavHost(
                            modifier = Modifier.fillMaxSize(),
                            onScreenChanged = { currentScreen.value = it },
                        )
                    }
                }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleConnectDeepLink(intent)
    }

    // Same flow as the SDK QR scan (parseConnectionUrl → updateRelay), but via a deep link, so the
    // sample can connect to the inspector on an emulator, which has no camera:
    // adb shell am start -a android.intent.action.VIEW -d "snapbug://connect?relay=localhost%3A8090&room=123456"
    private fun handleConnectDeepLink(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != "snapbug" || uri.host != "connect") return
        val relay = uri.getQueryParameter("relay")
        val room = uri.getQueryParameter("room")
        if (relay != null && room != null) {
            Snapbug.instance?.updateRelay(relayHost = relay, roomCode = room, serverHost = uri.getQueryParameter("host"))
            Toast.makeText(this, "Connecting via relay $relay (room $room)...", Toast.LENGTH_SHORT).show()
        }
    }

    fun triggerN2NOkHttp() {
        sampleActions?.sendOkHttp()
    }

    fun triggerN2NKtor() {
        sampleActions?.sendKtor()
    }

    fun triggerN2NAnalytics() {
        sampleActions?.sendAnalytics()
    }

    fun triggerN2NRoomInsert() {
        sampleActions?.insertDog()
    }
}

/** Accents for trying the sheet theme; `default` is Snapbug violet. */
private val SHEET_ACCENTS: Map<String, Long?> = linkedMapOf(
    "default" to null,
    "orange" to 0xFFFF9F0AL,
    "blue" to 0xFF0A84FFL,
    "green" to 0xFF30D158L,
    "pink" to 0xFFFF375FL,
)

/** "Sheet: Dark · Light · System" and "Accent: …" switches for the report sheet colors. */
@androidx.compose.runtime.Composable
private fun SheetThemePicker(mode: String, accent: String, onMode: (String) -> Unit, onAccent: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Report sheet", modifier = Modifier.align(androidx.compose.ui.Alignment.CenterVertically))
            listOf("dark" to "Dark", "light" to "Light", "system" to "System").forEach { (key, label) ->
                FilterChip(
                    selected = mode == key,
                    onClick = { onMode(key) },
                    label = { Text(label) },
                    modifier = Modifier.testTag("sheet_mode_$key"),
                )
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Accent", modifier = Modifier.align(androidx.compose.ui.Alignment.CenterVertically))
            SHEET_ACCENTS.forEach { (key, argb) ->
                FilterChip(
                    selected = accent == key,
                    onClick = { onAccent(key) },
                    label = { Text(if (key == "default") "Violet" else key.replaceFirstChar { it.uppercase() }) },
                    leadingIcon = {
                        androidx.compose.foundation.layout.Box(
                            Modifier
                                .size(12.dp)
                                .background(Color(argb ?: 0xFF8A74EEL), androidx.compose.foundation.shape.CircleShape),
                        )
                    },
                    modifier = Modifier.testTag("sheet_accent_$key"),
                )
            }
        }
    }
}
