package com.checkinbox.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryPolicyTest {

    @Test
    fun retries_only_transient_failures() {
        assertTrue(RetryPolicy.shouldRetry(CheckinResult.Failed("页面加载超时，检查网络或代理设置")))
        assertFalse(RetryPolicy.shouldRetry(CheckinResult.Failed("选择器没匹配到元素：.sign")))
    }

    @Test
    fun never_retries_unknown_because_it_may_have_checked_in() {
        assertFalse(RetryPolicy.shouldRetry(CheckinResult.Unknown("已提交，但没读到结果")))
    }

    @Test
    fun never_retries_success_or_login_required() {
        assertFalse(RetryPolicy.shouldRetry(CheckinResult.Success()))
        assertFalse(RetryPolicy.shouldRetry(CheckinResult.Already()))
        assertFalse(RetryPolicy.shouldRetry(CheckinResult.NeedLogin("需要重新登录")))
    }

    @Test
    fun attempt_budget_is_bounded_and_backoff_grows() {
        assertEquals(2, RetryPolicy.MAX_ATTEMPTS)
        assertTrue(RetryPolicy.hasNextAttempt(1))
        assertFalse(RetryPolicy.hasNextAttempt(2))
        assertTrue(RetryPolicy.delayMillis(1) < RetryPolicy.delayMillis(3))
        assertEquals(6_000L, RetryPolicy.delayMillis(10))
    }
}
