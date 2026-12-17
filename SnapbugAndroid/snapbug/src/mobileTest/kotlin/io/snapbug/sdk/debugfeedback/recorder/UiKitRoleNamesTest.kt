package io.snapbug.sdk.debugfeedback.recorder

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UiKitRoleNamesTest {

    @Test
    fun `known UIKit controls map onto roles`() {
        assertEquals("Button", UiKitRoleNames.roleFor("UIButton"))
        assertEquals("Switch", UiKitRoleNames.roleFor("UISwitch"))
        assertEquals("TextField", UiKitRoleNames.roleFor("UITextField"))
        assertEquals("Slider", UiKitRoleNames.roleFor("UISlider"))
    }

    @Test
    fun `private subclasses fall back to their public superclass name`() {
        assertEquals("Button", UiKitRoleNames.roleFor("_UIButtonBarButton"))
        assertEquals("Switch", UiKitRoleNames.roleFor("UISwitchModernVisualElement"))
    }

    @Test
    fun `an unknown class has no role`() {
        assertNull(UiKitRoleNames.roleFor("InitechBookingCell"))
    }

    @Test
    fun `a class name is never used as a label on its own`() {
        // A consumer class name can carry text ("ClientNameLabel"), so roles are given only for
        // known system classes.
        assertNull(UiKitRoleNames.roleFor("UILabel"))
    }

    @Test
    fun `remaining mapped controls resolve to their roles`() {
        // Pins every map entry not covered above, so none can be removed or mistyped unnoticed.
        // UITextView maps to "TextArea", not "TextView": that token is banned by the privacy guard
        // (TapLabelPrivacyTest) as the Android class with a dangerous `.text`.
        assertEquals("TextArea", UiKitRoleNames.roleFor("UITextView"))
        assertEquals("Stepper", UiKitRoleNames.roleFor("UIStepper"))
        assertEquals("SegmentedControl", UiKitRoleNames.roleFor("UISegmentedControl"))
        assertEquals("Cell", UiKitRoleNames.roleFor("UITableViewCell"))
        assertEquals("Cell", UiKitRoleNames.roleFor("UICollectionViewCell"))
    }
}
