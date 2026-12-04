package com.checkinbox.domain

import com.checkinbox.data.CheckinLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class LogQueryTest {

    @Test
    fun filterForLabel_mapsEveryLabel() {
        assertNull(LogQuery.filterForLabel("全部"))
        assertEquals("SUCCESS", LogQuery.filterForLabel("成功"))
        assertEquals("ALREADY", LogQuery.filterForLabel("已签"))
        assertEquals("FAILED", LogQuery.filterForLabel("失败"))
        assertEquals("NEED_LOGIN", LogQuery.filterForLabel("需登录"))
        assertEquals("UNKNOWN", LogQuery.filterForLabel("未知"))
        assertEquals("SKIPPED", LogQuery.filterForLabel("跳过"))
        assertNull(LogQuery.filterForLabel("不存在的标签"))
    }

    @Test
    fun statusMatches_nullFilterKeepsEverything() {
        assertTrue(LogQuery.statusMatches("SUCCESS", null))
        assertTrue(LogQuery.statusMatches("FAILED", null))
    }

    @Test
    fun statusMatches_filtersByExactStatus() {
        assertTrue(LogQuery.statusMatches("SUCCESS", "SUCCESS"))
        assertFalse(LogQuery.statusMatches("FAILED", "SUCCESS"))
    }

    @Test
    fun siteMatches_nullFilterKeepsEverything() {
        assertTrue(LogQuery.siteMatches(3L, null))
        assertTrue(LogQuery.siteMatches(9L, null))
    }

    @Test
    fun siteMatches_filtersByExactSite() {
        assertTrue(LogQuery.siteMatches(3L, 3L))
        assertFalse(LogQuery.siteMatches(9L, 3L))
    }

    @Test
    fun dayLabel_usesProvidedZone() {
        val zone = ZoneId.of("Asia/Shanghai")
        assertEquals("12月4日", LogQuery.dayLabel(Instant.parse("2026-12-03T16:30:00Z").toEpochMilli(), zone))
        assertEquals("12月4日", LogQuery.dayLabel(Instant.parse("2026-12-04T15:59:00Z").toEpochMilli(), zone))
        assertEquals("12月5日", LogQuery.dayLabel(Instant.parse("2026-12-04T16:01:00Z").toEpochMilli(), zone))
    }

    @Test
    fun groupByDay_keepsOrderAndSplitsAcrossDays() {
        val zone = ZoneId.of("Asia/Shanghai")
        val logs = listOf(
            log(1L, 7L, "SUCCESS", "a", Instant.parse("2026-12-04T16:01:00Z").toEpochMilli()),
            log(2L, 7L, "FAILED", "b", Instant.parse("2026-12-04T15:59:00Z").toEpochMilli()),
            log(3L, 7L, "ALREADY", "c", Instant.parse("2026-12-02T16:30:00Z").toEpochMilli())
        )
        val groups = LogQuery.groupByDay(logs, zone)
        assertEquals(listOf("12月5日", "12月4日", "12月3日"), groups.map { it.first })
        assertEquals(listOf(2L), groups[1].second.map { it.id })
    }

    @Test
    fun toCsv_emptyListIsBomPlusHeaderOnly() {
        assertEquals("\uFEFF时间,站点,结果,消息\n", LogQuery.toCsv(emptyList(), emptyMap()))
    }

    @Test
    fun toCsv_escapesCommasQuotesAndNewlines() {
        val log = log(id = 1L, siteId = 7L, status = "SUCCESS", message = "昨天,今天\n明天 \"好\"")
        val csv = LogQuery.toCsv(listOf(log), mapOf(7L to "签到站")) { "12-04 09:00" }
        val expected = "\uFEFF时间,站点,结果,消息\n" +
            "12-04 09:00,签到站,SUCCESS,\"昨天,今天\n明天 \"\"好\"\"\"\n"
        assertEquals(expected, csv)
    }

    @Test
    fun toCsv_fallsBackWhenSiteNameMissing() {
        val log = log(id = 2L, siteId = 99L, status = "FAILED", message = "打不开")
        val csv = LogQuery.toCsv(listOf(log), emptyMap()) { "12-04 09:00" }
        assertTrue(csv.contains("12-04 09:00,已删除的站点,FAILED,打不开"))
    }

    private fun log(id: Long, siteId: Long, status: String, message: String, ts: Long = 0L) = CheckinLog(
        id = id,
        siteId = siteId,
        accountId = null,
        ts = ts,
        status = status,
        message = message,
        screenshotPath = null
    )
}
