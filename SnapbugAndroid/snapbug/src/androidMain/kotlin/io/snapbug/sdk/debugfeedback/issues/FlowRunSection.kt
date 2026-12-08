package io.snapbug.sdk.debugfeedback.issues

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.snapbug.sdk.debugfeedback.flow.FlowManagerMessage
import io.snapbug.sdk.debugfeedback.flow.FlowRunState
import io.snapbug.sdk.debugfeedback.flow.FlowWaiting
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.theme.SnapbugPrimaryButton
import io.snapbug.sdk.debugfeedback.theme.SnapbugSdkRadii
import io.snapbug.tokens.SnapbugColors

/** Действия человека над прогоном issue — те же, что кнопки прогона во Flow на компьютере. */
internal class FlowRunActions(
    val answer: (answers: List<Pair<String, String>>) -> Unit,
    val gate: (action: String, comment: String?) -> Unit,
    val askManager: (text: String) -> Unit,
    val resolveManager: (msgId: String, apply: Boolean) -> Unit,
)

/** Прогон issue на телефоне: чего он ждёт от человека и чат его менеджера. */
@Composable
internal fun FlowRunSection(run: FlowRunState, actions: FlowRunActions) {
    run.waiting?.let { WaitingCard(it, actions) }
    ManagerChat(run, actions)
}

@Composable
private fun WaitingCard(waiting: FlowWaiting, actions: FlowRunActions) {
    val shape = RoundedCornerShape(SnapbugSdkRadii.card)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(SnapbugColors.surfaceContainer)
            .border(1.dp, SnapbugColors.accent.copy(alpha = 0.4f), shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            when (waiting.gate) {
                "gate0" -> Strings.runQuestionsTitle
                "gate1" -> Strings.runPlanTitle
                "gate2" -> Strings.runAcceptTitle
                "limit" -> Strings.runLimitTitle
                else -> Strings.flowWaiting
            },
            style = MaterialTheme.typography.titleSmall,
            color = SnapbugColors.accent,
        )
        waiting.message?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium)
        }
        if (waiting.gate == "gate0" && waiting.questions.isNotEmpty()) {
            QuestionsForm(waiting, actions)
        } else {
            GateForm(waiting.gate, actions)
        }
    }
}

@Composable
private fun QuestionsForm(waiting: FlowWaiting, actions: FlowRunActions) {
    val answers = remember(waiting) { mutableStateListOf(*Array(waiting.questions.size) { "" }) }
    waiting.questions.forEachIndexed { i, q ->
        Text(q.q, style = MaterialTheme.typography.bodyMedium)
        if (q.options.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                q.options.forEach { option ->
                    FilterChip(selected = answers[i] == option, onClick = { answers[i] = option }, label = { Text(option) })
                }
            }
        }
        OutlinedTextField(
            value = answers[i],
            onValueChange = { answers[i] = it },
            placeholder = { Text(Strings.runAnswerHint) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(SnapbugSdkRadii.panel),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        SnapbugPrimaryButton(onClick = { actions.answer(waiting.questions.mapIndexed { i, q -> q.q to answers[i] }) }) {
            Text(Strings.runSendAnswers)
        }
        TextButton(onClick = { actions.answer(emptyList()) }) { Text(Strings.runSkip) }
    }
}

@Composable
private fun GateForm(gate: String, actions: FlowRunActions) {
    var comment by remember(gate) { mutableStateOf("") }
    OutlinedTextField(
        value = comment,
        onValueChange = { comment = it },
        placeholder = { Text(Strings.runCommentHint) },
        modifier = Modifier.fillMaxWidth(),
        maxLines = 4,
        shape = RoundedCornerShape(SnapbugSdkRadii.panel),
    )
    val hasComment = comment.isNotBlank()
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (gate == "limit") {
            SnapbugPrimaryButton(onClick = { actions.gate("accept", null) }) { Text(Strings.runAcceptAsIs) }
        } else {
            SnapbugPrimaryButton(onClick = { actions.gate("approve", comment.ifBlank { null }) }) { Text(Strings.runApprove) }
        }
        if (gate == "gate2") {
            TextButton(onClick = { actions.gate("fix", comment) }, enabled = hasComment) { Text(Strings.runFix) }
        }
        TextButton(onClick = { actions.gate("reject", comment) }, enabled = hasComment) { Text(Strings.runReject) }
    }
}

@Composable
private fun ManagerChat(run: FlowRunState, actions: FlowRunActions) {
    Text(Strings.managerTitle, style = MaterialTheme.typography.titleSmall)
    run.manager.forEach { ManagerBubble(it, actions) }
    if (run.managerThinking) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            Text(Strings.askAiThinking, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.textSecondary)
        }
    }
    var text by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(Strings.managerHint) },
            modifier = Modifier.weight(1f),
            maxLines = 3,
            enabled = !run.managerThinking,
            shape = RoundedCornerShape(SnapbugSdkRadii.panel),
        )
        TextButton(
            onClick = {
                actions.askManager(text.trim())
                text = ""
            },
            enabled = text.isNotBlank() && !run.managerThinking,
        ) { Text(Strings.a11ySend) }
    }
}

@Composable
private fun ManagerBubble(message: FlowManagerMessage, actions: FlowRunActions) {
    val shape = RoundedCornerShape(SnapbugSdkRadii.large)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (message.fromUser) SnapbugColors.surfaceContainerHigh else SnapbugColors.surfaceContainer)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            message.text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (message.error) SnapbugColors.error else MaterialTheme.colorScheme.onSurface,
        )
        val action = message.action ?: return@Column
        (action.command ?: action.text)?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.textSecondary)
        }
        if (message.actionState == "proposed") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                // Команда — это shell на компьютере: с телефона её не запускаем (демон тоже откажет).
                if (action.kind == "command") {
                    Text(Strings.managerCommandOnComputer, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.textSecondary)
                } else {
                    TextButton(onClick = { actions.resolveManager(message.id, true) }) { Text(Strings.managerApply) }
                }
                TextButton(onClick = { actions.resolveManager(message.id, false) }) { Text(Strings.managerDismiss) }
            }
        }
    }
}
