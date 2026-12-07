package com.checkinbox.domain

import com.checkinbox.engine.CheckinResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettlePolicyTest {

    @Test
    fun `defaults match the documented contract`() {
        assertEquals(3, SettlePolicy.DEFAULT_ATTEMPTS)
        assertEquals(2_000, SettlePolicy.DEFAULT_INTERVAL_MS)
        assertEquals(8, SettlePolicy.MAX_ATTEMPTS)
        assertEquals(10_000, SettlePolicy.MAX_INTERVAL_MS)
    }

    @Test
    fun `attempts clamps negative and overflow`() {
        assertEquals(0, SettlePolicy.attempts(-5))
        assertEquals(0, SettlePolicy.attempts(0))
        assertEquals(3, SettlePolicy.attempts(3))
        assertEquals(SettlePolicy.MAX_ATTEMPTS, SettlePolicy.attempts(99))
    }

    @Test
    fun `intervalMs clamps negative and overflow`() {
        assertEquals(0, SettlePolicy.intervalMs(-1_000))
        assertEquals(2_000, SettlePolicy.intervalMs(2_000))
        assertEquals(SettlePolicy.MAX_INTERVAL_MS, SettlePolicy.intervalMs(999_999))
    }

    @Test
    fun `shouldRetry is true only for unknown`() {
        assertTrue(SettlePolicy.shouldRetry(CheckinResult.Unknown("x")))
        assertFalse(SettlePolicy.shouldRetry(CheckinResult.Success()))
        assertFalse(SettlePolicy.shouldRetry(CheckinResult.Already()))
        assertFalse(SettlePolicy.shouldRetry(CheckinResult.NeedLogin()))
        assertFalse(SettlePolicy.shouldRetry(CheckinResult.Failed("x")))
        assertFalse(SettlePolicy.shouldRetry(CheckinResult.Skipped("x")))
    }

    @Test
    fun `zero attempts means no reread`() {
        assertEquals(0L, SettlePolicy.totalWaitMs(0, 2_000))
        assertEquals("等待 0 秒后仍没有结果文案", SettlePolicy.waitText(0, 2_000))
    }

    @Test
    fun `totalWaitMs multiplies clamped values`() {
        assertEquals(6_000L, SettlePolicy.totalWaitMs(3, 2_000))
        // 越界输入按上限算：8 × 10 秒 = 80 秒封顶。
        assertEquals(80_000L, SettlePolicy.totalWaitMs(99, 99_999))
    }

    @Test
    fun `waitText rounds up to whole seconds`() {
        assertEquals("等待 6 秒后仍没有结果文案", SettlePolicy.waitText(3, 2_000))
        assertEquals("等待 1 秒后仍没有结果文案", SettlePolicy.waitText(1, 500))
    }
}
