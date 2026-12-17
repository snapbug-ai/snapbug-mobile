package io.snapbug.artboard.renderer.fixtures

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp

// Фикстуры теста рендера: сканер находит их в каталоге тестовых классов.

@Preview
@Composable
fun LoginScreenErrorPreview() {
    // Тема и режим инспекции доходят до превью: тёмный кадр — чёрный, светлый — белый.
    val color = if (isSystemInDarkTheme()) Color.Black else Color.White
    check(LocalInspectionMode.current) { "нет режима инспекции" }
    Box(Modifier.fillMaxSize().background(color))
}

@Preview(name = "Квадрат")
@Composable
private fun AvatarPreview() {
    Box(Modifier.size(40.dp).background(Color.Red))
}

@Preview
@Composable
fun BrokenScreenPreview() {
    error("Koin is not started")
}

@Preview
@Composable
fun WithParameterPreview(text: String) {
    Box(Modifier.size(10.dp))
}

@Preview
@Preview(name = "Второй")
@Composable
fun TwiceComponentPreview() {
    Box(Modifier.size(20.dp, 10.dp).background(Color.Blue))
}

@Preview
@Preview(uiMode = 0x20)
@Composable
fun LightAndNightPreview() {
    Box(Modifier.size(8.dp).background(Color.Gray))
}

@Preview
@Composable
fun AsyncLoadedScreenPreview() {
    // Как в abooka: данные грузятся на Dispatchers.Default и возвращаются в композицию. Между прыжками
    // сцена затихает — кадр, снятый по первому затишью, остался бы красным.
    var color by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(Color.Red) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        repeat(40) { i ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Thread.sleep(2) }
            color = if (i % 2 == 0) Color.Blue else Color.Red
        }
        color = Color.Green
    }
    Box(Modifier.fillMaxSize().background(color))
}

/** Провайдер-класс со значениями value-класса: функция превью получит хвост в имени и `long` вместо `Color`. */
class SwatchColors : PreviewParameterProvider<Color> {
    override val values = sequenceOf(Color.Red, Color.Green, Color.Blue)
}

@Preview
@Composable
fun SwatchPreview(@PreviewParameter(SwatchColors::class, limit = 2) color: Color) {
    Box(Modifier.size(12.dp).background(color))
}

/** Провайдер-object с подписями значений. */
object GreetingNames : PreviewParameterProvider<String> {
    override val values = sequenceOf("Аня", "Борис")
    override fun getDisplayName(index: Int): String = "Имя ${index + 1}"
}

@Preview
@Composable
fun GreetingScreenPreview(@PreviewParameter(GreetingNames::class) name: String) {
    Box(Modifier.size(10.dp).background(if (name == "Аня") Color.Red else Color.Blue))
}

class EmptyProvider : PreviewParameterProvider<String> {
    override val values = emptySequence<String>()
}

@Preview
@Composable
fun EmptyParameterPreview(@PreviewParameter(EmptyProvider::class) text: String) {
    Box(Modifier.size(10.dp))
}
