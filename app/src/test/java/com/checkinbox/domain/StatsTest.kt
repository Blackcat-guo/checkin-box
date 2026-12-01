package com.checkinbox.domain

import com.checkinbox.data.CheckinLog
import com.checkinbox.data.CheckinStatus
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class StatsTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 12, 1)

    private fun log(day: LocalDate, status: String, siteId: Long = 1, hour: Int = 9): CheckinLog =
        CheckinLog(
            siteId = siteId,
            ts = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli(),
            status = status
        )

    @Test
    fun daily_buckets_by_local_date_and_fills_gaps() {
        val logs = listOf(
            log(today, CheckinStatus.SUCCESS),
            log(today, CheckinStatus.ALREADY, siteId = 2),
            log(today.minusDays(2), CheckinStatus.FAILED)
        )
        val days = Stats.daily(logs, zone, today.toEpochDay(), 4)
        assertEquals(4, days.size)
        assertEquals(2, days[3].done)
        assertEquals(2, days[3].total)
        assertEquals(0, days[2].done)
        assertEquals(1, days[1].total)
        assertEquals(0, days[0].total)
        assertEquals(today.toEpochDay(), days[3].epochDay)
    }

    @Test
    fun daily_ignores_logs_outside_window() {
        val logs = listOf(log(today.minusDays(30), CheckinStatus.SUCCESS))
        val days = Stats.daily(logs, zone, today.toEpochDay(), 7)
        assertEquals(0, days.sumOf { it.total })
    }

    @Test
    fun streak_counts_backwards_and_tolerates_missing_today() {
        val logs = listOf(
            log(today.minusDays(1), CheckinStatus.SUCCESS),
            log(today.minusDays(2), CheckinStatus.ALREADY),
            log(today.minusDays(3), CheckinStatus.SUCCESS)
        )
        assertEquals(3, Stats.streakDays(logs, zone, today.toEpochDay()))
    }

    @Test
    fun streak_breaks_on_gap() {
        val logs = listOf(
            log(today, CheckinStatus.SUCCESS),
            log(today.minusDays(2), CheckinStatus.SUCCESS)
        )
        assertEquals(1, Stats.streakDays(logs, zone, today.toEpochDay()))
    }

    @Test
    fun streak_ignores_failed_only_days() {
        val logs = listOf(log(today, CheckinStatus.FAILED))
        assertEquals(0, Stats.streakDays(logs, zone, today.toEpochDay()))
    }

    @Test
    fun today_done_sites_deduplicates() {
        val logs = listOf(
            log(today, CheckinStatus.SUCCESS, siteId = 1),
            log(today, CheckinStatus.ALREADY, siteId = 1),
            log(today, CheckinStatus.SUCCESS, siteId = 2),
            log(today, CheckinStatus.FAILED, siteId = 3),
            log(today.minusDays(1), CheckinStatus.SUCCESS, siteId = 4)
        )
        assertEquals(2, Stats.todayDoneSites(logs, zone, today.toEpochDay()))
    }

    @Test
    fun level_is_monotonic() {
        assertEquals(0, Stats.level(0))
        assertEquals(1, Stats.level(1))
        assertEquals(2, Stats.level(2))
        assertEquals(3, Stats.level(3))
        assertEquals(4, Stats.level(5))
    }
}