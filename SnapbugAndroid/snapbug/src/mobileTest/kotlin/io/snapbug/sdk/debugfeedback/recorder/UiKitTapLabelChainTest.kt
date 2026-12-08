package io.snapbug.sdk.debugfeedback.recorder

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UiKitTapLabelChainTest {

    @Test
    fun `the documented depth cap is exactly twelve`() {
        // Пин на буквальное значение: тесты ниже параметризованы через
        // MAX_DEPTH и потому продолжали бы зеленеть, если бы кто-то тихо
        // поменял константу — сдвинулась бы только точка отсечения, а не сам
        // факт наличия отсечения. Это выяснилось на teeth-check: смена 12→13
        // не завалила ни один из относительных тестов ниже.
        assertEquals(12, UiKitTapLabelChain.MAX_DEPTH)
    }

    @Test
    fun `identifier beats role on the same node`() {
        val nodes = sequenceOf(UiKitViewNode(accessibilityIdentifier = "submitButton", className = "UIButton"))
        assertEquals("submitButton", UiKitTapLabelChain.resolve(nodes))
    }

    @Test
    fun `a blank identifier is skipped and falls back to the role`() {
        val nodes = sequenceOf(UiKitViewNode(accessibilityIdentifier = "   ", className = "UIButton"))
        assertEquals("Button", UiKitTapLabelChain.resolve(nodes))
    }

    @Test
    fun `an empty identifier is skipped and falls back to the role`() {
        val nodes = sequenceOf(UiKitViewNode(accessibilityIdentifier = "", className = "UISwitch"))
        assertEquals("Switch", UiKitTapLabelChain.resolve(nodes))
    }

    @Test
    fun `a node with neither identifier nor role falls through to its parent`() {
        val nodes = sequenceOf(
            UiKitViewNode(accessibilityIdentifier = null, className = "InitechBookingCell"),
            UiKitViewNode(accessibilityIdentifier = "parentId", className = "UIButton"),
        )
        assertEquals("parentId", UiKitTapLabelChain.resolve(nodes))
    }

    @Test
    fun `a match within the depth cap is found`() {
        val nodes = infiniteNoMatchWithMatchAt(index = UiKitTapLabelChain.MAX_DEPTH - 1)
        assertEquals("Button", UiKitTapLabelChain.resolve(nodes))
    }

    @Test
    fun `a match beyond the depth cap is never reached`() {
        val nodes = infiniteNoMatchWithMatchAt(index = UiKitTapLabelChain.MAX_DEPTH)
        assertNull(UiKitTapLabelChain.resolve(nodes))
    }

    @Test
    fun `the depth cap stops pulling further nodes from an infinite sequence`() {
        var pulled = 0
        val nodes = generateSequence(0) { it + 1 }.map { index ->
            pulled++
            UiKitViewNode(accessibilityIdentifier = null, className = "InitechBookingCell$index")
        }
        assertNull(UiKitTapLabelChain.resolve(nodes))
        assertEquals(UiKitTapLabelChain.MAX_DEPTH, pulled)
    }

    @Test
    fun `an unknown class never surfaces its own class name as a label`() {
        val nodes = sequenceOf(UiKitViewNode(accessibilityIdentifier = null, className = "InitechBookingCell"))
        assertNull(UiKitTapLabelChain.resolve(nodes))
    }

    @Test
    fun `no nodes at all resolves to null`() {
        assertNull(UiKitTapLabelChain.resolve(emptySequence()))
    }

    /** An infinite stream of no-match nodes with exactly one `UIButton` node at [index]. */
    private fun infiniteNoMatchWithMatchAt(index: Int): Sequence<UiKitViewNode> =
        generateSequence(0) { it + 1 }.map { i ->
            if (i == index) {
                UiKitViewNode(accessibilityIdentifier = null, className = "UIButton")
            } else {
                UiKitViewNode(accessibilityIdentifier = null, className = "InitechBookingCell$i")
            }
        }
}
