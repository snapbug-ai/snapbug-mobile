package io.snapbug.sdk.debugfeedback.sheet

import io.snapbug.sdk.debugfeedback.internal.Strings
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShakeChooserTest {

    @AfterTest
    fun reset() {
        Strings.forceRussianForTests = null
    }

    @Test
    fun `chooser offers screenshot then video then issues`() {
        assertEquals(listOf(ShakeChoice.SCREENSHOT, ShakeChoice.VIDEO, ShakeChoice.ISSUES), shakeChoices())
    }

    @Test
    fun `only the screenshot choice keeps the captured frame`() {
        assertTrue(keepsShakeScreenshot(ShakeChoice.SCREENSHOT))
        assertFalse(keepsShakeScreenshot(ShakeChoice.VIDEO))
        assertFalse(keepsShakeScreenshot(ShakeChoice.ISSUES))
        assertFalse(keepsShakeScreenshot(null), "dismissing the chooser discards the screenshot")
    }

    @Test
    fun `labels are localized`() {
        Strings.forceRussianForTests = false
        assertEquals(listOf("Screenshot", "Video", "Issues"), shakeChoices().map { it.label() })
        Strings.forceRussianForTests = true
        assertEquals(listOf("Скриншот", "Видео", "Задачи"), shakeChoices().map { it.label() })
    }
}
