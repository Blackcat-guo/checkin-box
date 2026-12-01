package com.checkinbox.engine

import com.checkinbox.data.CheckinStatus

/**
 * 失败重试策略（DESIGN §11 R3）。
 *
 * 红线：UNKNOWN 表示"可能已经签到成功、只是没看到结果"，重试会重复签到，所以永不重试；
 * NEED_LOGIN 重试多少次都一样；只有明确的、可复现的页面加载/超时类失败才值得再来一次。
 */
object RetryPolicy {

    const val MAX_ATTEMPTS = 2

    private val TRANSIENT_MARKERS = listOf("加载超时", "timeout", "Timeout", "连接", "网络")

    /** 这一次的失败是否值得重试（只在 FAILED 且是页面加载类问题时为 true）。 */
    fun shouldRetry(result: CheckinResult): Boolean {
        if (result.status != CheckinStatus.FAILED) return false
        return TRANSIENT_MARKERS.any { result.message.contains(it) }
    }

    /** 第 attempt 次（从 1 开始）失败后是否还有下一次。 */
    fun hasNextAttempt(attempt: Int): Boolean = attempt < MAX_ATTEMPTS

    /** 重试前的等待，避免把站点打成 DDoS。 */
    fun delayMillis(attempt: Int): Long = (1_500L * attempt).coerceAtMost(6_000L)
}
