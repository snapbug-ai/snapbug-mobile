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
 * «Нужно ваше решение» на Android (SNA-228): системное уведомление по [FlowDecisions.needed], тап —
 * карточка задачи ([TaskDetailActivity]), где отвечают на вопросы и принимают план. Без разрешения
 * на уведомления (Android 13+) молчит: решение по-прежнему ждёт в «Задачах».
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
        // Решение принято (здесь, на десктопе или автопилотом) — уведомление больше не зовёт к действию:
        // снимаем его вместе с бейджами, по тому же набору ждущих задач.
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
        // Вопрос планировщика — прямо в уведомлении: видно, о чём спрашивают, ещё до открытия.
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
        // Одно уведомление на задачу: новое ожидание того же прогона заменяет прежнее.
        mgr.notify(decision.taskId, 0, notification)
    }
}
