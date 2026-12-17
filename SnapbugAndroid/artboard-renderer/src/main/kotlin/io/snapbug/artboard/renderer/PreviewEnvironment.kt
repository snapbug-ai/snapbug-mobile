package io.snapbug.artboard.renderer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.currentComposer
import androidx.compose.ui.platform.LocalInspectionMode
import java.lang.reflect.Method
import java.lang.reflect.ParameterizedType
import java.util.Locale

/**
 * Окружение превью: режим инспекции (как в IDE — превью показывают заглушки вместо сети и картинок)
 * и тема системы.
 */
@Composable
internal fun PreviewEnvironment(isDark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalInspectionMode provides true) {
        SystemTheme.provide(isDark, content)
    }
}

@Composable
internal fun InvokePreview(method: Method, arguments: List<Any?>) {
    invokePreview(method, arguments, currentComposer)
}

/**
 * Тема системы для `isSystemInDarkTheme()` на JVM.
 *
 * На skiko-платформах её задаёт только `LocalSystemTheme`. В Compose Multiplatform 1.12 он стал
 * internal и сменил тип на `org.jetbrains.skiko.SystemTheme`, в 1.13 тип вернулся (проверено по 1.11–1.13),
 * поэтому ищется через reflection: рендер работает с Compose клиента, а не с тем, против которого
 * собран. Не нашёлся — тёмная тема недоступна, и кадр в тёмной теме честно падает, а не выходит
 * светлым под видом тёмного.
 */
internal object SystemTheme {
    private class Bridge(val local: ProvidableCompositionLocal<Any?>, val light: Any, val dark: Any)

    private val bridge: Bridge? by lazy { find() }

    val supported: Boolean get() = bridge != null

    @Composable
    fun provide(isDark: Boolean, content: @Composable () -> Unit) {
        val b = bridge
        if (b == null) {
            check(!isDark) { "тёмная тема недоступна: в этой версии Compose не найден LocalSystemTheme" }
            content()
            return
        }
        CompositionLocalProvider(b.local provides (if (isDark) b.dark else b.light), content = content)
    }

    @Suppress("UNCHECKED_CAST")
    private fun find(): Bridge? {
        val loader = SystemTheme::class.java.classLoader
        for (holder in listOf("androidx.compose.ui.SystemThemeKt", "androidx.compose.ui.SystemTheme_skikoKt")) {
            val getter = runCatching { Class.forName(holder, true, loader).getMethod("getLocalSystemTheme") }
                .getOrNull() ?: continue
            val local = runCatching { getter.invoke(null) }.getOrNull() as? ProvidableCompositionLocal<Any?> ?: continue
            val type = (getter.genericReturnType as? ParameterizedType)?.actualTypeArguments?.firstOrNull() as? Class<*>
                ?: continue
            val constants = type.enumConstants ?: continue
            fun named(n: String) = constants.firstOrNull { (it as Enum<*>).name.lowercase(Locale.ROOT) == n }
            val light = named("light") ?: continue
            val dark = named("dark") ?: continue
            return Bridge(local, light, dark)
        }
        return null
    }
}
