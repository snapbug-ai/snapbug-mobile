package io.snapbug.sdk.debugfeedback.shake

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Пороги калибровки уровней чувствительности. Раньше жил внутри
 * `ShakeAlgorithmTest`, но этот тест проверяет только сам enum
 * [ShakeSensitivity], а не поведение детектора — перенесён сюда, когда
 * `ShakeAlgorithm` уехал в `report` (`mobileMain`) и его конструктор перестал знать
 * про [ShakeSensitivity] (см. report/.../ShakeAlgorithm.kt).
 */
class ShakeSensitivityTest {

    @Test
    fun `sensitivity thresholds are exactly the specified values`() {
        assertEquals(2.9, ShakeSensitivity.LOW.thresholdG)
        assertEquals(4, ShakeSensitivity.LOW.requiredPeaks)
        assertEquals(2.2, ShakeSensitivity.MEDIUM.thresholdG)
        assertEquals(3, ShakeSensitivity.MEDIUM.requiredPeaks)
        assertEquals(1.6, ShakeSensitivity.HIGH.thresholdG)
        assertEquals(2, ShakeSensitivity.HIGH.requiredPeaks)
        assertTrue(ShakeSensitivity.LOW.thresholdG > ShakeSensitivity.HIGH.thresholdG)
    }
}
