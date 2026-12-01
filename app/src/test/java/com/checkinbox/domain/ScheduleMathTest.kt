package com.checkinbox.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ScheduleMathTest {

    private val zone = ZoneId.of("Asia/Shanghai")
    private val hour = 60L * 60L * 1000L

    private fun millis(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun delay_to_later_today() {
        val now = millis(2026, 12, 1, 8, 0)
        assertEquals(3600_000L, ScheduleMath.nextDelayMillis(9, now, zone))
    }

    @Test
    fun delay_to_tomorrow_when_passed() {
        val now = millis(2026, 12, 1, 10, 30)
        assertEquals(22 * hour + 30 * 60_000L, ScheduleMath.nextDelayMillis(9, now, zone))
    }

    @Test
    fun exactly_now_goes_to_tomorrow() {
        val now = millis(2026, 12, 1, 9, 0)
        assertEquals(24 * hour, ScheduleMath.nextDelayMillis(9, now, zone))
    }

    @Test
    fun hour_is_clamped() {
        val now = millis(2026, 12, 1, 0, 0)
        assertEquals(23 * hour, ScheduleMath.nextDelayMillis(24, now, zone))
        assertEquals(24 * hour, ScheduleMath.nextDelayMillis(-3, now, zone))
    }
}
