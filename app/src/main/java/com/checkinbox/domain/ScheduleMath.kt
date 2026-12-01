package com.checkinbox.domain

import java.time.Instant
import java.time.ZoneId

/** 定时签到的纯计算部分：不碰 WorkManager，便于 JVM 单测。 */
object ScheduleMath {

    /** 把小时夹到 0..23，越界取最近的一端。 */
    fun clampHour(hour: Int): Int = hour.coerceIn(0, 23)

    /**
     * 距离下一次 hour:00 还有多少毫秒。
     * 今天该时刻已过（或正好是现在）就顺延到明天——刚设完不该立刻跑一次。
     */
    fun nextDelayMillis(hour: Int, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val h = clampHour(hour)
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
        var target = now.toLocalDate().atTime(h, 0).atZone(zone)
        if (!target.isAfter(now)) target = target.plusDays(1)
        return target.toInstant().toEpochMilli() - nowMillis
    }
}
