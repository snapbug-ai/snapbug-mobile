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
        // Имя класса потребителя может нести текст («ClientNameLabel») —
        // роль отдаём только для известных системных классов.
        assertNull(UiKitRoleNames.roleFor("UILabel"))
    }

    @Test
    fun `remaining mapped controls resolve to their roles`() {
        // Пин на каждую запись карты, которую не покрывают тесты выше — без
        // него запись можно удалить или опечатать незаметно ни для одного
        // теста. UITextView специально не "TextView": этот токен запрещён
        // сторожем приватности (TapLabelPrivacyTest) как имя Android-класса
        // с опасным `.text`.
        assertEquals("TextArea", UiKitRoleNames.roleFor("UITextView"))
        assertEquals("Stepper", UiKitRoleNames.roleFor("UIStepper"))
        assertEquals("SegmentedControl", UiKitRoleNames.roleFor("UISegmentedControl"))
        assertEquals("Cell", UiKitRoleNames.roleFor("UITableViewCell"))
        assertEquals("Cell", UiKitRoleNames.roleFor("UICollectionViewCell"))
    }
}
