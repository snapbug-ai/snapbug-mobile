package io.snapbug.sdk.debugfeedback.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

class SnapbugButtonsTest {

    @Test
    fun button_shape_is_pill() {
        assertEquals(RoundedCornerShape(50), SnapbugSdkButtonShape)
    }

    @Test
    fun button_height_is_38dp() {
        assertEquals(38.dp, SnapbugSdkButtonHeight)
    }
}
