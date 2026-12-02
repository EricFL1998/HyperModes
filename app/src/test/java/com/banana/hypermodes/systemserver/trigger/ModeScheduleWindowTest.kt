package com.banana.hypermodes.systemserver.trigger

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModeScheduleWindowTest {
    @Test
    fun `Monday overnight schedule begins Monday evening and ends Tuesday morning`() {
        val monday = listOf(1)
        assertFalse(ModeScheduleWindow.contains("22:00", "07:00", monday, LocalDateTime.parse("2026-11-30T06:00")))
        assertTrue(ModeScheduleWindow.contains("22:00", "07:00", monday, LocalDateTime.parse("2026-11-30T22:00")))
        assertTrue(ModeScheduleWindow.contains("22:00", "07:00", monday, LocalDateTime.parse("2026-12-01T06:59")))
        assertFalse(ModeScheduleWindow.contains("22:00", "07:00", monday, LocalDateTime.parse("2026-12-01T07:00")))
    }

    @Test
    fun `alarm follows the end weekday for overnight windows only`() {
        assertEquals(listOf(2, 1), ModeScheduleWindow.endDays("22:00", "07:00", listOf(1, 7)))
        assertEquals(listOf(1, 7), ModeScheduleWindow.endDays("09:00", "17:00", listOf(1, 7)))
    }
}
