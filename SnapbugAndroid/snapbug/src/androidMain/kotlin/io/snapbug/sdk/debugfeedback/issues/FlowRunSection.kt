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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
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

/** The user's actions on an issue run: the same as the run buttons in Flow on the computer. */
internal class FlowRunActions(
    val answer: (answers: List<Pair<String, String>>) -> Unit,
    val gate: (action: String, comment: String?) -> Unit,
    val askManager: (text: String) -> Unit,
    val resolveManager: (msgId: String, apply: Boolean) -> Unit,
    val startFix: (autopilot: Boolean) -> Unit = {},
    val dismiss: () -> Unit = {},
)

/** «Починить» / «Отклонить» with the Autopilot switch, for a report no run is working on yet. */
@Composable
internal fun StartFixCard(actions: FlowRunActions, initialAutopilot: Boolean, error: String?) {
    var autopilot by rememberSaveable { mutableStateOf(initialAutopilot) }
    var sent by remember { mutableStateOf(false) }
    // A refusal (no repository, the computer is offline) brings the buttons back.
    LaunchedEffect(error) { if (error != null) sent = false }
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
        Text(Strings.runStartTitle, style = MaterialTheme.typography.titleSmall, color = SnapbugColors.accent)
        Text(Strings.runStartHint, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.textSecondary)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Strings.autopilot, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(
                checked = autopilot,
                onCheckedChange = { autopilot = it },
                enabled = !sent,
                colors = SwitchDefaults.colors(checkedTrackColor = SnapbugColors.accent),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SnapbugPrimaryButton(
                onClick = {
                    sent = true
                    actions.startFix(autopilot)
                },
                enabled = !sent,
            ) { Text(Strings.runStart) }
            TextButton(
                onClick = {
                    sent = true
                    actions.dismiss()
                },
                enabled = !sent,
            ) { Text(Strings.runDismiss) }
        }
    }
}

/**
 * The issue's run on the phone, in three parts placed apart on the task screen: what the run waits
 * for from the person (this card, near the top), the manager's messages ([ManagerMessages], right
 * above the composer) and the pinned message field ([ManagerComposer]).
 */
@Composable
internal fun FlowWaitingSection(waiting: FlowWaiting, actions: FlowRunActions) {
    WaitingCard(waiting, actions)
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
                "command" -> Strings.runCommandTitle
                else -> Strings.flowWaiting
            },
            style = MaterialTheme.typography.titleSmall,
            color = SnapbugColors.accent,
        )
        waiting.message?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium)
        }
        if (waiting.gate == "command") {
            // Not a gate: the fix is applied on the computer, the phone only shows it.
            Text(Strings.runCommandHint, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.textSecondary)
        } else if (waiting.gate == "gate0" && waiting.questions.isNotEmpty()) {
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
            // Stacked full width: long options wrap instead of hiding behind a horizontal scroll.
            Column(modifier = Modifier.fillMaxWidth()) {
                q.options.forEach { option ->
                    FilterChip(
                        selected = answers[i] == option,
                        onClick = { answers[i] = option },
                        label = { Text(option, modifier = Modifier.padding(vertical = 6.dp)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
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
internal fun ManagerMessages(run: FlowRunState, actions: FlowRunActions) {
    Text(Strings.managerTitle, style = MaterialTheme.typography.titleSmall)
    run.manager.forEach { ManagerBubble(it, actions) }
    if (run.managerThinking) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
            Text(Strings.askAiThinking, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.textSecondary)
        }
    }
}

/** The manager's message field, pinned under the task screen like a chat composer. */
@Composable
internal fun ManagerComposer(run: FlowRunState, actions: FlowRunActions, modifier: Modifier = Modifier) {
    var text by rememberSaveable { mutableStateOf("") }
    val canSend = text.isNotBlank() && !run.managerThinking
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(Strings.managerHint) },
            modifier = Modifier.weight(1f),
            maxLines = 3,
            enabled = !run.managerThinking,
            shape = RoundedCornerShape(SnapbugSdkRadii.panel),
        )
        IconButton(
            onClick = {
                actions.askManager(text.trim())
                text = ""
            },
            enabled = canSend,
            modifier = Modifier.clip(CircleShape).background(if (canSend) SnapbugColors.accent else SnapbugColors.surfaceContainerHigh),
        ) {
            Icon(
                Icons.AutoMirrored.Filled.Send,
                contentDescription = Strings.a11ySend,
                tint = if (canSend) SnapbugColors.onAccent else SnapbugColors.textTertiary,
            )
        }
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
                // A command or config fix runs shell on the computer: we don't run it from the phone (the daemon would refuse too).
                if (action.kind == "command" || action.kind == "config") {
                    Text(Strings.managerCommandOnComputer, style = MaterialTheme.typography.bodySmall, color = SnapbugColors.textSecondary)
                } else {
                    TextButton(onClick = { actions.resolveManager(message.id, true) }) { Text(Strings.managerApply) }
                }
                TextButton(onClick = { actions.resolveManager(message.id, false) }) { Text(Strings.managerDismiss) }
            }
        }
    }
}
