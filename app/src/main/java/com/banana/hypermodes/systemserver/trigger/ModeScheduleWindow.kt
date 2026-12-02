package com.banana.hypermodes.systemserver.trigger

import java.time.LocalDateTime

internal object ModeScheduleWindow {
    fun contains(
        startTime: String,
        endTime: String,
        startDays: List<Int>,
        now: LocalDateTime = LocalDateTime.now(),
        fullDayWhenEqual: Boolean = false
    ): Boolean {
        val start = minuteOfDay(startTime) ?: return false
        val end = minuteOfDay(endTime) ?: return false
        if (start == end) return fullDayWhenEqual

        val current = now.hour * 60 + now.minute
        if (end > start) return current in start..<end && now.dayOfWeek.value in startDays
        if (current >= start) return now.dayOfWeek.value in startDays
        return current < end && now.dayOfWeek.minus(1).value in startDays
    }

    fun endDays(startTime: String, endTime: String, startDays: List<Int>): List<Int> {
        val start = minuteOfDay(startTime) ?: return startDays
        val end = minuteOfDay(endTime) ?: return startDays
        return if (end < start) startDays.map { it % 7 + 1 } else startDays
    }

    fun minuteOfDay(time: String): Int? {
        val parts = time.split(':')
        if (parts.size != 2) return null
        val hour = parts[0].toIntOrNull() ?: return null
        val minute = parts[1].toIntOrNull() ?: return null
        if (hour !in 0..23 || minute !in 0..59) return null
        return hour * 60 + minute
    }
}
