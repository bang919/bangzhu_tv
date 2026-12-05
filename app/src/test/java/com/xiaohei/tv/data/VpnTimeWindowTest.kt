package com.xiaohei.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime
import java.time.ZonedDateTime

class VpnTimeWindowTest {
    @Test
    fun defaultWindowStartsAtSevenAndEndsAtMidnight() {
        val window = VpnTimeWindow()
        assertFalse(window.contains(LocalTime.of(18, 59)))
        assertTrue(window.contains(LocalTime.of(19, 0)))
        assertTrue(window.contains(LocalTime.of(23, 59)))
        assertFalse(window.contains(LocalTime.MIDNIGHT))
    }

    @Test
    fun customWindowCanContinueAfterMidnight() {
        val window = VpnTimeWindow(LocalTime.of(21, 30), LocalTime.of(2, 15))
        assertTrue(window.contains(LocalTime.MIDNIGHT))
        assertTrue(window.contains(LocalTime.of(2, 14)))
        assertFalse(window.contains(LocalTime.of(2, 15)))
        assertFalse(window.contains(LocalTime.of(21, 29)))
    }

    @Test
    fun nextBoundaryRollsOverToTheFollowingDay() {
        val window = VpnTimeWindow()
        val start = ZonedDateTime.parse("2026-12-04T19:00:00+08:00[Asia/Shanghai]")
        assertEquals(start, window.nextBoundary(start.minusMinutes(1)))
        assertEquals(start.plusHours(5), window.nextBoundary(start))
        assertEquals(start.plusDays(1), window.nextBoundary(start.plusHours(5)))
    }

    @Test
    fun daytimeWindowEndsOnTheSameDay() {
        val window = VpnTimeWindow(LocalTime.of(9, 15), LocalTime.of(17, 30))
        val start = ZonedDateTime.parse("2026-12-04T09:15:00+08:00[Asia/Shanghai]")
        assertTrue(window.contains(start.toLocalTime()))
        assertFalse(window.contains(window.end))
        assertEquals(start.with(window.end), window.nextBoundary(start))
    }
}
