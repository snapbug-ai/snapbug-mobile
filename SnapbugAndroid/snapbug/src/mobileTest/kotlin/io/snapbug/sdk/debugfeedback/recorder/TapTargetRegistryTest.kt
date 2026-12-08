package io.snapbug.sdk.debugfeedback.recorder

import androidx.compose.ui.geometry.Rect
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TapTargetRegistryTest {

    private val root = Any()

    @AfterTest
    fun tearDown() = TapTargetRegistry.clear()

    @Test
    fun `point outside every target has no label`() {
        val key = TapTargetRegistry.nextKey()
        TapTargetRegistry.update(key, id = "save_button", role = "Button", bounds = Rect(0f, 0f, 10f, 10f), root = root)

        assertNull(TapTargetRegistry.labelAt(50f, 50f, root = root))
    }

    @Test
    fun `the smallest target containing the point wins`() {
        val outer = TapTargetRegistry.nextKey()
        val inner = TapTargetRegistry.nextKey()
        TapTargetRegistry.update(outer, id = "card", role = null, bounds = Rect(0f, 0f, 100f, 100f), root = root)
        TapTargetRegistry.update(inner, id = "card_delete", role = null, bounds = Rect(10f, 10f, 30f, 30f), root = root)

        assertEquals("card_delete", TapTargetRegistry.labelAt(20f, 20f, root = root))
        assertEquals("card", TapTargetRegistry.labelAt(80f, 80f, root = root))
    }

    @Test
    fun `a removed target stops matching`() {
        val key = TapTargetRegistry.nextKey()
        TapTargetRegistry.update(key, id = "save_button", role = "Button", bounds = Rect(0f, 0f, 10f, 10f), root = root)
        TapTargetRegistry.remove(key)

        assertNull(TapTargetRegistry.labelAt(5f, 5f, root = root))
    }

    @Test
    fun `role is appended to the identifier when present`() {
        val key = TapTargetRegistry.nextKey()
        TapTargetRegistry.update(key, id = "save_button", role = "Button", bounds = Rect(0f, 0f, 10f, 10f), root = root)

        assertEquals("save_button", TapTargetRegistry.labelAt(5f, 5f, root = root))
    }

    @Test
    fun `role alone labels an untagged target`() {
        val key = TapTargetRegistry.nextKey()
        TapTargetRegistry.update(key, id = "", role = "Checkbox", bounds = Rect(0f, 0f, 10f, 10f), root = root)

        assertEquals("Checkbox", TapTargetRegistry.labelAt(5f, 5f, root = root))
    }

    @Test
    fun `the compose root flag is off until the wrapper announces itself`() {
        assertEquals(false, TapTargetRegistry.isComposeRootActive())

        TapTargetRegistry.setComposeRootActive(true)
        assertEquals(true, TapTargetRegistry.isComposeRootActive())

        TapTargetRegistry.setComposeRootActive(false)
        assertEquals(false, TapTargetRegistry.isComposeRootActive())
    }

    @Test
    fun `identical bounds in different roots do not cross-match`() {
        val mainWindow = Any()
        val popupWindow = Any()
        val mainKey = TapTargetRegistry.nextKey()
        val popupKey = TapTargetRegistry.nextKey()
        val sameBounds = Rect(0f, 0f, 10f, 10f)
        TapTargetRegistry.update(mainKey, id = "main_button", role = null, bounds = sameBounds, root = mainWindow)
        TapTargetRegistry.update(popupKey, id = "popup_button", role = null, bounds = sameBounds, root = popupWindow)

        assertEquals("main_button", TapTargetRegistry.labelAt(5f, 5f, root = mainWindow))
        assertEquals("popup_button", TapTargetRegistry.labelAt(5f, 5f, root = popupWindow))
    }

    @Test
    fun `a lookup in an unregistered root matches nothing`() {
        val key = TapTargetRegistry.nextKey()
        TapTargetRegistry.update(key, id = "save_button", role = "Button", bounds = Rect(0f, 0f, 10f, 10f), root = root)

        assertNull(TapTargetRegistry.labelAt(5f, 5f, root = Any()))
    }
}
