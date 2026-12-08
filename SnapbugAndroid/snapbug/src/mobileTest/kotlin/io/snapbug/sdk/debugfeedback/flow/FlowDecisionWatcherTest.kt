package io.snapbug.sdk.debugfeedback.flow

import io.snapbug.sdk.Protocol
import io.snapbug.sdk.plugins.debugfeedback.FlowEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FlowDecisionWatcherTest {
    private val To = Protocol.ToDevice.DebugFeedback.Method
    private val watcher = FlowDecisionWatcher { taskId -> if (taskId == "mine") "Кнопка не жмётся" else null }

    private fun update(taskId: String, gate: String?) = FlowEvent(
        To.RunUpdate,
        if (gate == null) """{"taskId":"$taskId","flowStatus":"started"}"""
        else """{"taskId":"$taskId","flowStatus":"waiting","waiting":{"gate":"$gate","message":"Посмотрите план"}}""",
    )

    @Test
    fun `own waiting run is announced once per gate`() {
        assertEquals(DecisionNeeded("mine", "gate1", "Посмотрите план", "Кнопка не жмётся"), watcher.onEvent(update("mine", "gate1")))
        // Демон досылает ждущие прогоны при каждом подключении — второй раз не беспокоим.
        assertNull(watcher.onEvent(update("mine", "gate1")))
        assertEquals("gate2", watcher.onEvent(update("mine", "gate2"))?.gate)
        assertEquals(setOf("mine"), watcher.waiting)
    }

    @Test
    fun `question of the planner goes into the decision and the waiting set follows the run`() {
        val event = FlowEvent(
            To.RunUpdate,
            """{"taskId":"mine","waiting":{"gate":"gate0","questions":[{"q":"На каком языке карточка?","options":["Приложения"]}]}}""",
        )
        assertEquals("На каком языке карточка?", watcher.onEvent(event)?.question)
        assertEquals(setOf("mine"), watcher.waiting)
        watcher.onEvent(update("mine", null))
        assertEquals(emptySet(), watcher.waiting)
    }

    @Test
    fun `same gate after the run moved on is a new decision`() {
        watcher.onEvent(update("mine", "gate1"))
        assertNull(watcher.onEvent(update("mine", null)))
        assertEquals("gate1", watcher.onEvent(update("mine", "gate1"))?.gate)
    }

    @Test
    fun `reports of other devices and other events are ignored`() {
        assertNull(watcher.onEvent(update("someone-else", "gate1")))
        assertEquals(emptySet(), watcher.waiting)
        assertNull(watcher.onEvent(FlowEvent(To.ManagerUpdate, """{"taskId":"mine"}""")))
    }
}
