package io.snapbug.sdk.debugfeedback.flow

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import io.snapbug.sdk.debugfeedback.internal.Strings
import io.snapbug.sdk.debugfeedback.issues.TaskDetailActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * "Your decision needed" on Android: a system notification for [FlowDecisions.needed]; a tap opens
 * the task card ([TaskDetailActivity]) where questions are answered and the plan is accepted. Without the
 * notification permission (Android 13+) it stays silent: the decision still waits in "Tasks".
 */
@OptIn(ExperimentalAtomicApi::class)
internal object DecisionNotifier {
    private const val CHANNEL_ID = "snapbug_decisions"
    private val started = AtomicBoolean(false)

    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val app = context.applicationContext
        FlowDecisions.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope.launch {
            FlowDecisions.needed.collect { show(app, it) }
        }
        // The decision was made (here, on the desktop or by autopilot), so the notification no longer calls for action:
        // remove it together with the badges, using the same set of waiting tasks.
        scope.launch {
            var shown = emptySet<String>()
            FlowDecisions.pending.collect { waiting ->
                val mgr = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                (shown - waiting).forEach { mgr.cancel(it, 0) }
                shown = waiting
            }
        }
    }

    private fun show(context: Context, decision: DecisionNeeded) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && mgr.getNotificationChannel(CHANNEL_ID) == null) {
            mgr.createNotificationChannel(NotificationChannel(CHANNEL_ID, Strings.decisionNeeded, NotificationManager.IMPORTANCE_HIGH))
        }
        val open = PendingIntent.getActivity(
            context,
            decision.taskId.hashCode(),
            TaskDetailActivity.intent(context, decision.taskId, focusRun = true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = decision.question
            ?: listOfNotNull(Strings.decisionGate(decision.gate), decision.title?.let { "«$it»" }).joinToString(" · ")
        val details = listOfNotNull(
            decision.question?.let { Strings.decisionGate(decision.gate) },
            decision.title?.let { "«$it»" }.takeIf { decision.question != null },
            decision.message.takeIf { decision.question == null },
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(context)
        }
        val notification = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(Strings.decisionNeeded)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText((listOf(text) + details).joinToString("\n")))
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, Strings.decisionAnswer, open).build())
            .setAutoCancel(true)
            .build()
        // One notification per task: a new wait of the same run replaces the previous one.
        mgr.notify(decision.taskId, 0, notification)
    }
}
