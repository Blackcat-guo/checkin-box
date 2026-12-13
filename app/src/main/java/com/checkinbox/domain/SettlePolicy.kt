package com.checkinbox.domain

import com.checkinbox.engine.CheckinResult
import com.checkinbox.engine.SettleSpec

/**
 * 等待重读窗口（R11）：一次签到在判定前可能还没出结果。
 *
 * 真实站点常见两种时间差：
 * 1. 点击后前端 fetch → 转圈 → 几秒后才渲染「签到成功 +5」；
 * 2. 排队/冷却期，页面先显示「正在验证，请稍候」，真正的结论更晚。
 *
 * 所以判定不能只看一次快照：结果不明（UNKNOWN）时再读几遍，
 * 一旦出现确定结果（成功/已签/需登录/失败）立刻结束，不做固定时长的死等。
 *
 * 所有入参按"脏数据"对待：越界收敛到合法区间，不抛异常。
 * attempts = 0 表示不重读（只判一次），给用户留一个关掉等待的口子。
 */
object SettlePolicy {

    /** 默认重读次数：3 次，配合 2 秒间隔最多多等 6 秒。 */
    const val DEFAULT_ATTEMPTS = 3

    /** 默认重读间隔：2 秒。 */
    const val DEFAULT_INTERVAL_MS = 2_000

    /** 重读次数上限：8 次。再多就该去查站点是不是挂了。 */
    const val MAX_ATTEMPTS = 8

    /** 重读间隔上限：10 秒。8 × 10 秒 = 80 秒，是单站等待的硬天花板。 */
    const val MAX_INTERVAL_MS = 10_000

    fun attempts(raw: Int): Int = raw.coerceIn(0, MAX_ATTEMPTS)

    fun intervalMs(raw: Int): Int = raw.coerceIn(0, MAX_INTERVAL_MS)

    /**
     * 实际生效的窗口：规则没配 settle（null）时用默认 3 次 × 2 秒；
     * 显式写了 attempts = 0 表示用户主动关掉等待，就真的不重读。
     * 越界值在这里一并收敛，调用方不必重复判断。
     */
    fun effective(spec: SettleSpec?): SettleSpec =
        if (spec == null) SettleSpec(DEFAULT_ATTEMPTS, DEFAULT_INTERVAL_MS)
        else SettleSpec(attempts(spec.attempts), intervalMs(spec.intervalMs))

    /** 已判出确定结果就不再等：只有 UNKNOWN 值得重读，成功/失败/需登录都直接收工。 */
    fun shouldRetry(result: CheckinResult): Boolean = result is CheckinResult.Unknown

    /** 这一轮总共打算等多久（毫秒），用于给用户一句可预期的提示。 */
    fun totalWaitMs(rawAttempts: Int, rawIntervalMs: Int): Long =
        attempts(rawAttempts).toLong() * intervalMs(rawIntervalMs).toLong()

    /** 次数用尽仍是 UNKNOWN 时的文案：「等待 6 秒后仍没有结果文案」。 */
    fun waitText(rawAttempts: Int, rawIntervalMs: Int): String {
        val ms = totalWaitMs(rawAttempts, rawIntervalMs)
        val seconds = if (ms <= 0L) 0L else (ms + 999L) / 1_000L
        return "等待 " + seconds + " 秒后仍没有结果文案"
    }
}
