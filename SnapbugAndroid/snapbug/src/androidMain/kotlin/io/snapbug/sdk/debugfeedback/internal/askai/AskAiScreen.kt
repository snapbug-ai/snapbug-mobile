package io.snapbug.sdk.debugfeedback.internal.askai

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.snapbug.sdk.Snapbug
import io.snapbug.sdk.SnapbugConnectionState
import io.snapbug.sdk.R
import io.snapbug.sdk.debugfeedback.SnapbugDebugFeedbackSdk
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkButtonShape
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import io.snapbug.sdk.plugins.debugfeedback.SnapbugDebugFeedbackPlugin
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.snapbug.sdk.debugfeedback.askai.ASK_PERSONAS
import io.snapbug.sdk.debugfeedback.flow.FlowChatClient
import io.snapbug.sdk.debugfeedback.flow.FlowChatMessage
import io.snapbug.sdk.debugfeedback.flow.activity
import io.snapbug.sdk.debugfeedback.flow.displayText
import io.snapbug.sdk.debugfeedback.flow.firstMessageText
import io.snapbug.sdk.debugfeedback.flow.questionOptions
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.collectAsState
import io.snapbug.sdk.debugfeedback.internal.Strings
import java.io.File

/** Approximate height of the disconnected banner, used to inset the chat list. */
private val BANNER_HEIGHT = 44.dp

/**
 * Chat with the Flow agent on the computer (the same one as in Snapbug Fix "Chats"): the daemon proxies
 * requests to the engine and pushes the reply as it is written ([FlowChatClient]). Chat from the phone is
 * code-reading only; the first message carries the role and the screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AskAiScreen(onBack: () -> Unit, initialScreenshotPath: String? = null) {
    var question by remember { mutableStateOf("") }
    var persona by remember { mutableStateOf("qa") }
    var notice by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val plugin = remember {
        try { Snapbug.instance?.getPlugin(SnapbugDebugFeedbackPlugin::class) } catch (_: Throwable) { null }
    }
    val client = remember(plugin) {
        plugin?.let { p -> FlowChatClient({ method, body -> p.sendFlow(method, body) }, p.flowEvents, scope) }
    }
    val chat by (client?.chat ?: remember { MutableStateFlow(null) }).collectAsState()
    val chats by (client?.chats ?: remember { MutableStateFlow(null) }).collectAsState()

    // The screenshot from the annotation screen goes as an attachment of the very first message; after that it's in the chat history.
    var attachedImageBase64 by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(initialScreenshotPath) {
        val path = initialScreenshotPath ?: return@LaunchedEffect
        val encoded = withContext(Dispatchers.IO) {
            File(path).takeIf { it.exists() }?.let { Base64.encodeToString(it.readBytes(), Base64.NO_WRAP) }
        }
        if (encoded != null) attachedImageBase64 = encoded
    }
    val attachedPreview = remember(attachedImageBase64) {
        attachedImageBase64?.let {
            runCatching {
                val bytes = Base64.decode(it, Base64.NO_WRAP)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }

    // Live desktop connection state: when the SDK is unpaired or the link drops,
    // answers can never arrive — tell the user instead of silently failing.
    val connected by produceState(
        initialValue = runCatching {
            Snapbug.instance?.connectionState?.value is SnapbugConnectionState.Connected
        }.getOrDefault(false)
    ) {
        val flow = runCatching { Snapbug.instance?.connectionState }.getOrNull()
        if (flow == null) {
            value = false
        } else {
            flow.collect { value = it is SnapbugConnectionState.Connected }
        }
    }

    LaunchedEffect(client) { client?.listChats() }
    LaunchedEffect(client) { client?.errors?.collect { notice = Strings.flowError(it) } }

    val messages = remember(chat) { chat?.messages.orEmpty().map { it.toUi() } }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    fun sendText(text: String) {
        val c = client ?: return
        if (text.isBlank()) return
        notice = null
        val first = chat?.messages.isNullOrEmpty()
        val screen = SnapbugDebugFeedbackSdk.currentConfig().screenNameProvider?.invoke()
        c.send(if (first) firstMessageText(text, persona, screen) else text, attachedImageBase64)
        attachedImageBase64 = null
    }

    val readOnly = chat?.edits == true
    AskAiContent(
        messages = messages,
        question = question,
        onQuestionChange = { question = it },
        persona = persona,
        onPersonaChange = { persona = it },
        branchOptions = emptyList(),
        selectedBranch = "",
        defaultBranch = "",
        onBranchChange = {},
        sending = readOnly,
        connected = connected,
        attachedPreview = attachedPreview,
        onRemoveAttachment = { attachedImageBase64 = null },
        onSend = {
            sendText(question)
            question = ""
        },
        onBack = onBack,
        listState = listState,
        notice = if (readOnly) Strings.flowChatWithEdits else notice,
        busy = chat?.busy == true,
        onStop = { client?.stop() },
        onOption = ::sendText,
        history = chats.orEmpty().map { it.id to it.title },
        onOpenChat = { id ->
            notice = null
            client?.openChat(id)
            client?.listChats()
        },
    )
}

private fun FlowChatMessage.toUi() = ChatMessage(
    id = id,
    role = if (fromUser) Role.USER else Role.ASSISTANT,
    content = displayText(),
    isLoading = pending && displayText().isBlank(),
    activity = activity(),
    options = questionOptions(),
    isError = error != null && text.isBlank(),
)

/**
 * Stateless body of [AskAiScreen]: the chat, the attachment chip and the input bar. The wrapper owns
 * the plugin streams, the request/timeout bookkeeping and the attached screenshot; the
 * screenshot tests render this with fixtures.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AskAiContent(
    messages: List<ChatMessage>,
    question: String,
    onQuestionChange: (String) -> Unit,
    persona: String,
    onPersonaChange: (String) -> Unit,
    branchOptions: List<String>,
    selectedBranch: String,
    defaultBranch: String,
    onBranchChange: (String) -> Unit,
    sending: Boolean,
    connected: Boolean,
    attachedPreview: ImageBitmap?,
    onRemoveAttachment: () -> Unit,
    onSend: () -> Unit,
    onBack: () -> Unit,
    listState: LazyListState = rememberLazyListState(),
    /** Note above the chat: a daemon refusal or "this chat is read-only". */
    notice: String? = null,
    /** The agent is replying — "Stop" in the header. */
    busy: Boolean = false,
    onStop: () -> Unit = {},
    /** Tap on an answer option for the agent's question. */
    onOption: (String) -> Unit = {},
    /** Project chats: id → title; `null` in [onOpenChat] — a new chat. */
    history: List<Pair<String, String>> = emptyList(),
    onOpenChat: (String?) -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(Strings.menuAskAi) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = Strings.a11yBack)
                    }
                },
                actions = {
                    if (busy) {
                        IconButton(onClick = onStop) {
                            Icon(Icons.Filled.Close, contentDescription = Strings.askAiStop)
                        }
                    }
                    ChatsMenu(history = history, onOpenChat = onOpenChat)
                },
                windowInsets = WindowInsets.statusBars,
            )
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .imePadding(),
            ) {
                if (attachedPreview != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Image(
                            bitmap = attachedPreview,
                            contentDescription = Strings.a11yAttachedScreenshot,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(SnapbugSdkRadii.small)),
                        )
                        Text(
                            Strings.askAiScreenshotAttached,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onRemoveAttachment) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = Strings.a11yRemove,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                InputBar(
                    question = question,
                    onQuestionChange = onQuestionChange,
                    persona = persona,
                    onPersonaChange = onPersonaChange,
                    branchOptions = branchOptions,
                    selectedBranch = selectedBranch,
                    defaultBranch = defaultBranch,
                    onBranchChange = onBranchChange,
                    sending = sending,
                    onSend = onSend,
                )
            }
        },
    ) { innerPadding ->
        Box(Modifier.fillMaxSize()) {
            if (messages.isEmpty()) {
                EmptyState(Modifier.fillMaxSize().padding(innerPadding))
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        top = innerPadding.calculateTopPadding() + 8.dp + if (!connected || notice != null) BANNER_HEIGHT else 0.dp,
                        bottom = innerPadding.calculateBottomPadding() + 8.dp,
                        start = 16.dp,
                        end = 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(messages, key = { it.id }) { msg ->
                        ChatBubble(msg, onOption = onOption)
                    }
                }
            }

            if (!connected || notice != null) {
                DisconnectedBanner(
                    text = if (!connected) Strings.askAiNotConnected else notice.orEmpty(),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = innerPadding.calculateTopPadding()),
                )
            }
        }
    }
}

@Composable
private fun DisconnectedBanner(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = Strings.a11yWarning,
            tint = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                painter = painterResource(R.drawable.snapbug_ic_bot),
                contentDescription = null, // decorative: the title below says it all
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(48.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                Strings.askAiEmptyTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                Strings.askAiEmptyHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                lineHeight = 18.sp,
            )
        }
    }
}

@Composable
private fun ChatsMenu(history: List<Pair<String, String>>, onOpenChat: (String?) -> Unit) {
    // Box + DropdownMenu, not ExposedDropdownMenuBox — see BranchDropdown.
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.AutoMirrored.Filled.List, contentDescription = Strings.askAiHistory)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(Strings.askAiNewChat) },
                onClick = { onOpenChat(null); expanded = false },
            )
            for ((id, title) in history) {
                DropdownMenuItem(
                    text = { Text(title, maxLines = 1) },
                    onClick = { onOpenChat(id); expanded = false },
                )
            }
        }
    }
}

@Composable
private fun ChatBubble(message: ChatMessage, onOption: (String) -> Unit = {}) {
    val isUser = message.role == Role.USER
    val bubbleColor = if (isUser)
        MaterialTheme.colorScheme.primary
    else
        MaterialTheme.colorScheme.surfaceVariant

    val textColor = if (isUser)
        MaterialTheme.colorScheme.onPrimary
    else
        MaterialTheme.colorScheme.onSurfaceVariant

    val alignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart

    Column(Modifier.fillMaxWidth()) {

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = alignment,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = SnapbugSdkRadii.large,
                        topEnd = SnapbugSdkRadii.large,
                        bottomStart = if (isUser) SnapbugSdkRadii.large else 4.dp,
                        bottomEnd = if (isUser) 4.dp else SnapbugSdkRadii.large,
                    )
                )
                .background(bubbleColor)
                .padding(12.dp),
        ) {
            when {
                message.isLoading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            message.activity ?: Strings.askAiThinking,
                            color = textColor.copy(alpha = 0.7f),
                            maxLines = 1,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                isUser -> {
                    Text(
                        text = message.content,
                        color = textColor,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        MarkdownText(
                            text = message.content,
                            color = if (message.isError) MaterialTheme.colorScheme.error else textColor,
                        )
                        message.activity?.let {
                            Text(
                                it,
                                color = textColor.copy(alpha = 0.6f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
    if (message.options.isNotEmpty()) {
        // Stacked full width: long options wrap instead of hiding behind a horizontal scroll.
        Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
            message.options.forEach { option ->
                FilterChip(
                    selected = false,
                    onClick = { onOption(option) },
                    label = { Text(option, modifier = Modifier.padding(vertical = 6.dp)) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InputBar(
    question: String,
    onQuestionChange: (String) -> Unit,
    persona: String,
    onPersonaChange: (String) -> Unit,
    branchOptions: List<String>,
    selectedBranch: String,
    defaultBranch: String,
    onBranchChange: (String) -> Unit,
    sending: Boolean,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        // Persona chips
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ASK_PERSONAS.forEach { (key, label) ->
                FilterChip(
                    selected = persona == key,
                    onClick = { onPersonaChange(key) },
                    label = { Text(label, style = MaterialTheme.typography.labelLarge) },
                )
            }
        }

        if (branchOptions.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            BranchDropdown(
                options = branchOptions,
                selected = selectedBranch,
                defaultBranch = defaultBranch,
                onSelected = onBranchChange,
            )
        }

        Spacer(Modifier.height(8.dp))

        // Input + send
        Row(
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = question,
                onValueChange = onQuestionChange,
                placeholder = { Text(Strings.askAiPlaceholder) },
                modifier = Modifier.weight(1f),
                maxLines = 4,
                enabled = !sending,
                shape = RoundedCornerShape(SnapbugSdkRadii.panel),
            )
            IconButton(
                onClick = onSend,
                enabled = !sending && question.isNotBlank(),
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        if (!sending && question.isNotBlank())
                            MaterialTheme.colorScheme.primary
                        else
                            MaterialTheme.colorScheme.surfaceVariant
                    ),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = Strings.a11ySend,
                    tint = if (!sending && question.isNotBlank())
                        MaterialTheme.colorScheme.onPrimary
                    else
                        MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun BranchDropdown(
    options: List<String>,
    selected: String,
    defaultBranch: String,
    onSelected: (String) -> Unit,
) {
    // Deliberately NOT ExposedDropdownMenuBox: that API's binary signature
    // changed across Material3 versions, and this SDK is embedded into host
    // apps that ship their own Material3 → NoSuchMethodError at runtime. Box +
    // DropdownMenu + DropdownMenuItem are stable across every Material3 version.
    var expanded by remember { mutableStateOf(false) }
    val shown = selected.ifBlank { defaultBranch }.ifBlank { Strings.askAiBranch }
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            shape = SnapbugSdkButtonShape,
        ) {
            Text(
                text = shown,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            for (branch in options) {
                DropdownMenuItem(
                    text = { Text(if (branch == defaultBranch) "$branch (default)" else branch) },
                    onClick = { onSelected(branch); expanded = false },
                )
            }
        }
    }
}
