package io.snapbug.sdk.debugfeedback.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class SnapbugSdkShapesTest {

    @Test
    fun graphite_radii_values() {
        assertEquals(6.dp, SnapbugSdkRadii.extraSmall)
        assertEquals(9.dp, SnapbugSdkRadii.small)
        assertEquals(12.dp, SnapbugSdkRadii.panel)
        assertEquals(16.dp, SnapbugSdkRadii.large)
        assertEquals(22.dp, SnapbugSdkRadii.card)
    }

    @Test
    fun shapes_use_graphite_radii() {
        assertEquals(RoundedCornerShape(6.dp), snapbugSdkShapes.extraSmall)
        assertEquals(RoundedCornerShape(9.dp), snapbugSdkShapes.small)
        assertEquals(RoundedCornerShape(12.dp), snapbugSdkShapes.medium)
        assertEquals(RoundedCornerShape(22.dp), snapbugSdkShapes.large)
    }

    @Test
    fun dialog_shape_is_card_not_pill() {
        // AlertDialog/bottom sheets read extraLarge; a pill clips them into an oval (SNA-80).
        assertEquals(RoundedCornerShape(22.dp), snapbugSdkShapes.extraLarge)
    }

    @Test
    fun pill_shape_is_fully_rounded() {
        assertEquals(RoundedCornerShape(50), SnapbugSdkPillShape)
    }
}
