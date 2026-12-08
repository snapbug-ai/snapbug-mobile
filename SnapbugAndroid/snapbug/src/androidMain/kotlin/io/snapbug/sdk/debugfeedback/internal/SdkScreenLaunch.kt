package io.snapbug.sdk.debugfeedback.internal

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent

/**
 * Открывает экран SDK (Задачи, Спросить AI, Подключить…).
 *
 * Из Activity — без `NEW_TASK`: экран ложится в задачу вызывающего, поверх него, и Back
 * возвращает туда, откуда открыли. Это важно для шторки отчёта (SNA-268): у неё своя задача
 * (`taskAffinity=""`), и с `NEW_TASK` ссылка уходила в задачу хоста, а шторка оставалась жить
 * в спрятанной задаче — следующий тап по пузырю приносил её назад со старым скриншотом.
 * Из сервиса/контекста приложения Activity нет — тогда `NEW_TASK`, как и раньше.
 */
internal fun Context.startSdkScreen(intent: Intent) {
    val activity = findActivity()
    if (activity != null) {
        activity.startActivity(intent)
    } else {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Activity под [Context] (Compose `LocalContext` может быть обёрткой). */
internal fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.findActivity()
    else -> null
}
