package io.snapbug.sdk.debugfeedback.overlay

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** SNA-271: пузырь по умолчанию только на время записи; «всегда на экране» — опция. */
class BubbleVisibilityTest {

    @Test
    fun `по умолчанию пузыря нет пока нет записи`() {
        assertFalse(bubbleVisible(alwaysShowBubble = false, isRecording = false, snapbugScreenInFront = false))
    }

    @Test
    fun `во время записи пузырь виден и по умолчанию`() {
        assertTrue(bubbleVisible(alwaysShowBubble = false, isRecording = true, snapbugScreenInFront = false))
    }

    @Test
    fun `запись кончилась — пузырь уходит`() {
        val recording = bubbleVisible(alwaysShowBubble = false, isRecording = true, snapbugScreenInFront = false)
        val after = bubbleVisible(alwaysShowBubble = false, isRecording = false, snapbugScreenInFront = false)
        assertEquals(true to false, recording to after)
    }

    @Test
    fun `режим всегда на экране — пузырь виден и без записи`() {
        assertTrue(bubbleVisible(alwaysShowBubble = true, isRecording = false, snapbugScreenInFront = false))
    }

    @Test
    fun `свой экран Snapbug спереди прячет пузырь в любом режиме`() {
        // Galaxy S10: пузырь «всегда на экране» лёг на ✕ шторки.
        for (always in listOf(true, false)) {
            for (recording in listOf(true, false)) {
                assertFalse(
                    bubbleVisible(alwaysShowBubble = always, isRecording = recording, snapbugScreenInFront = true),
                    "always=$always recording=$recording",
                )
            }
        }
    }

    @Test
    fun `на время снимка пузыря нет`() {
        assertFalse(
            bubbleVisible(alwaysShowBubble = true, isRecording = false, snapbugScreenInFront = false, capturing = true),
        )
    }

    @Test
    fun `удержания только у пузыря в покое — во время записи только тап и перетаскивание`() {
        assertTrue(bubbleHoldGesturesEnabled(isRecording = false))
        assertFalse(bubbleHoldGesturesEnabled(isRecording = true))
        // Пузырь записи: удержание не взводится, касание — стоп.
        val gesture = BubbleGesture(dragThresholdSq = 25f * 25f)
        assertFalse(gesture.onDown(10f, 10f, longPressEnabled = bubbleHoldGesturesEnabled(isRecording = true)))
        assertFalse(gesture.onLongPressTimeout())
        assertEquals(
            BubbleAction.STOP_RECORDING,
            bubbleActionFor(gesture.onUp(), isRecording = true, overDismissTarget = false),
        )
    }

    @Test
    fun `разрешение поверх окон при старте нужно только пузырю на экране в покое`() {
        assertFalse(overlayPermissionNeededAtStart(alwaysShowBubble = false, shakeCanOpenReport = true))
        assertTrue(overlayPermissionNeededAtStart(alwaysShowBubble = true, shakeCanOpenReport = true))
        // Шейк не открывает отчёт — пузырь единственный вход, ему нужно разрешение.
        assertTrue(overlayPermissionNeededAtStart(alwaysShowBubble = false, shakeCanOpenReport = false))
    }

    @Test
    fun `без шейка пузырь на экране — иначе входа может не остаться`() {
        // RN/Flutter на iOS без quick action, Android без ярлыка и без POST_NOTIFICATIONS.
        assertTrue(bubbleShownWhenIdle(alwaysShowBubble = false, shakeCanOpenReport = false))
        assertTrue(bubbleShownWhenIdle(alwaysShowBubble = true, shakeCanOpenReport = false))
        assertTrue(bubbleShownWhenIdle(alwaysShowBubble = true, shakeCanOpenReport = true))
        assertFalse(bubbleShownWhenIdle(alwaysShowBubble = false, shakeCanOpenReport = true))
    }

    @Test
    fun `тоггл шейка в шторке переключает пузырь на ходу`() {
        fun idleVisible(shakeOn: Boolean) = bubbleVisible(
            alwaysShowBubble = bubbleShownWhenIdle(alwaysShowBubble = false, shakeCanOpenReport = shakeOn),
            isRecording = false,
            snapbugScreenInFront = false,
        )
        // Выключили шейк — пузырь появился; включили обратно — ушёл (режим по умолчанию).
        assertEquals(listOf(false, true, false), listOf(idleVisible(true), idleVisible(false), idleVisible(true)))
        // Пока шторка спереди, пузыря нет и после выключения: он появится, когда она закроется.
        assertFalse(
            bubbleVisible(
                alwaysShowBubble = bubbleShownWhenIdle(alwaysShowBubble = false, shakeCanOpenReport = false),
                isRecording = false,
                snapbugScreenInFront = true,
            ),
        )
    }

    @Test
    fun `отложенная точка входа срабатывает только вскоре после нажатия`() {
        assertTrue(pendingEntryFresh(createdAtMs = 1_000, nowMs = 1_400))
        assertTrue(pendingEntryFresh(createdAtMs = 1_000, nowMs = 1_000 + PENDING_ENTRY_TTL_MS))
        assertFalse(pendingEntryFresh(createdAtMs = 1_000, nowMs = 1_001 + PENDING_ENTRY_TTL_MS))
        // Часы назад (не должно быть с elapsedRealtime) — не доверяем.
        assertFalse(pendingEntryFresh(createdAtMs = 5_000, nowMs = 1_000))
    }
}
