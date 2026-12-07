package com.checkinbox.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PacePolicyTest {

    @Test
    fun `minIntervalMinutes clamps negative and overflow`() {
        assertEquals(0, PacePolicy.minIntervalMinutes(-5))
        assertEquals(0, PacePolicy.minIntervalMinutes(0))
        assertEquals(1440, PacePolicy.minIntervalMinutes(1440))
        assertEquals(PacePolicy.MAX_INTERVAL_MINUTES, PacePolicy.minIntervalMinutes(Int.MAX_VALUE))
    }

    @Test
    fun `actionDelayMs clamps negative to zero and overflow to max`() {
        assertEquals(0, PacePolicy.actionDelayMs(-1))
        assertEquals(0, PacePolicy.actionDelayMs(0))
        assertEquals(800, PacePolicy.actionDelayMs(800))
        assertEquals(PacePolicy.MAX_ACTION_DELAY_MS, PacePolicy.actionDelayMs(99_999))
    }

    @Test
    fun `skipReason returns null when interval is zero`() {
        assertNull(PacePolicy.skipReason(lastRunAt = 1_000L, minIntervalMinutes = 0, now = 1_001L))
    }

    @Test
    fun `skipReason returns null when never run`() {
        assertNull(PacePolicy.skipReason(lastRunAt = null, minIntervalMinutes = 60, now = 10_000L))
        assertNull(PacePolicy.skipReason(lastRunAt = 0L, minIntervalMinutes = 60, now = 10_000L))
        assertNull(PacePolicy.skipReason(lastRunAt = -1L, minIntervalMinutes = 60, now = 10_000L))
    }

    @Test
    fun `skipReason blocks when elapsed is short of interval`() {
        val now = 1_000_000L
        val reason = PacePolicy.skipReason(lastRunAt = now - 60_000L, minIntervalMinutes = 10, now = now)
        assertNotNull(reason)
        assertEquals("距上次签到不足 10 分钟", reason)
    }

    @Test
    fun `skipReason allows exactly at interval`() {
        val now = 1_000_000L
        assertNull(PacePolicy.skipReason(lastRunAt = now - 10 * 60_000L, minIntervalMinutes = 10, now = now))
    }

    @Test
    fun `skipReason allows clock rollback`() {
        val now = 1_000L
        assertNull(PacePolicy.skipReason(lastRunAt = 9_000L, minIntervalMinutes = 10, now = now))
    }

    @Test
    fun `durationText formats minutes and hours`() {
        assertEquals("45 分钟", PacePolicy.durationText(45))
        assertEquals("0 分钟", PacePolicy.durationText(0))
        assertEquals("2 小时", PacePolicy.durationText(120))
        assertEquals("1 小时 30 分钟", PacePolicy.durationText(90))
    }

    @Test
    fun `jitteredActionDelayMs keeps zero when pause disabled`() {
        assertEquals(0, PacePolicy.jitteredActionDelayMs(0, java.util.Random(1)))
        assertEquals(0, PacePolicy.jitteredActionDelayMs(-1, java.util.Random(1)))
    }

    @Test
    fun `jitteredActionDelayMs stays in the jitter band around base`() {
        val rnd = java.util.Random(2026)
        // 800ms 基准：±25% → [600, 1000]。
        repeat(50) {
            val v = PacePolicy.jitteredActionDelayMs(800, rnd)
            assertTrue("抖动值 $v 低于下限", v >= 600)
            assertTrue("抖动值 $v 超过上限", v <= 1000)
        }
    }

    @Test
    fun `jitteredActionDelayMs clamps to max delay`() {
        val rnd = java.util.Random(7)
        repeat(50) {
            val v = PacePolicy.jitteredActionDelayMs(99_999, rnd)
            assertTrue("抖动值 $v 超过上限", v <= PacePolicy.MAX_ACTION_DELAY_MS)
            assertTrue("抖动值 $v 跌破下限", v >= 3_750)
        }
    }

    @Test
    fun `jitteredActionDelayMs actually jitters across samples`() {
        val rnd = java.util.Random(42)
        val seen = java.util.HashSet<Int>()
        repeat(30) { seen.add(PacePolicy.jitteredActionDelayMs(800, rnd)) }
        assertTrue("抖动没有产生不同取值，随机性失效", seen.size > 1)
    }
}
