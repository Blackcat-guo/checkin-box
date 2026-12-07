package com.checkinbox.domain

import java.util.Random

/**
 * 站内节奏（B2）：两件与时间有关的事，都做成纯 JVM 逻辑，方便单测。
 *
 * 1. [minIntervalMinutes] —— 同一站点两次签到之间至少隔多久。0 = 不限制。
 *    用途：批量签到里某个站刚手动跑过，就别再跑一次（既省流量也少一次风控暴露）。
 * 2. [actionDelayMs] —— 规则里连续动作之间的停顿。默认 800ms，太快容易被判定为脚本。
 *
 * 所有入参都按"脏数据"对待：越界一律收敛到合法区间，而不是抛异常。
 */
object PacePolicy {

    /** 两次签到的最大间隔上限：7 天。再长就等于关掉签名，没意义。 */
    const val MAX_INTERVAL_MINUTES = 10_080

    /** 动作停顿上限：5 秒。再长就该用 WAIT 动作显式表达。 */
    const val MAX_ACTION_DELAY_MS = 5_000

    /** 动作停顿默认值：既有一定的"人味"，又不至于把整批签到拖慢。 */
    const val DEFAULT_ACTION_DELAY_MS = 800

    fun minIntervalMinutes(raw: Int): Int = raw.coerceIn(0, MAX_INTERVAL_MINUTES)

    /** 负值视为 0（不允许负延迟），超过上限收敛到上限。 */
    fun actionDelayMs(raw: Int): Int = if (raw <= 0) 0 else raw.coerceAtMost(MAX_ACTION_DELAY_MS)

    /** 抖动幅度：在基准停顿的 ±25% 之间随机取值，避免每站动作节奏完全一致、被风控识别为脚本。 */
    const val JITTER_RATIO = 0.25f

    /**
     * 带随机抖动的动作停顿。以 [actionDelayMs] 的收敛结果为基准，在 ±[JITTER_RATIO] 区间内取随机值，
     * 并夹取到 [1, MAX_ACTION_DELAY_MS]；基准为 0（用户关掉停顿）时仍返回 0，不凭空制造等待。
     *
     * 抽的是 [random]，方便单测固定种子复现；[CheckinRunner] 侧传进程级随机源。
     */
    fun jitteredActionDelayMs(raw: Int, random: Random): Int {
        val base = actionDelayMs(raw)
        if (base <= 0) return 0
        val spread = (base * JITTER_RATIO).toInt()
        val min = (base - spread).coerceAtLeast(1)
        val max = (base + spread).coerceAtMost(MAX_ACTION_DELAY_MS)
        if (min >= max) return min
        return min + random.nextInt(max - min + 1)
    }

    /**
     * 该不该因为"距上次太近"而跳过这一站。返回 null = 可以跑；非 null = 跳过理由（直接展示给用户）。
     *
     * 边界说明：
     * - 间隔为 0、或从没跑过（lastRunAt 为空/非正数）→ 不拦。
     * - 正好等于间隔 → 允许跑（用户设的是"至少 N 分钟"，到点就放行）。
     * - lastRunAt 在未来（用户改过系统时间）→ 不拦，否则会永久跳过，反而更糟。
     */
    fun skipReason(lastRunAt: Long?, minIntervalMinutes: Int, now: Long): String? {
        val interval = minIntervalMinutes(minIntervalMinutes)
        if (interval <= 0) return null
        if (lastRunAt == null || lastRunAt <= 0L) return null
        val elapsed = now - lastRunAt
        if (elapsed < 0L) return null
        val intervalMs = interval.toLong() * 60_000L
        if (elapsed >= intervalMs) return null
        return "距上次签到不足 " + durationText(interval)
    }

    /** 把分钟数说成人话：90 → "1 小时 30 分钟"。 */
    fun durationText(minutes: Int): String {
        val safe = minutes.coerceAtLeast(0)
        if (safe < 60) return safe.toString() + " 分钟"
        val hours = safe / 60
        val rest = safe % 60
        return if (rest == 0) hours.toString() + " 小时" else hours.toString() + " 小时 " + rest + " 分钟"
    }
}
