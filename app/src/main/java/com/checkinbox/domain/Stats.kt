package com.checkinbox.domain

import com.checkinbox.data.CheckinLog
import com.checkinbox.data.CheckinStatus
import java.time.Instant
import java.time.ZoneId

/** 某一天的成绩：total 为当天全部签到次数，done 为成功 + 今日已签。 */
data class DayCount(val epochDay: Long, val done: Int, val total: Int)

/**
 * 从签到日志派生的统计数据。刻意做成纯函数（输入日志 + 时区 + 当前时间），
 * 这样热力图和"连续天数"可以在 JVM 单测里验证，不依赖设备时钟。
 */
object Stats {

    private fun isDone(status: String): Boolean =
        status == CheckinStatus.SUCCESS || status == CheckinStatus.ALREADY

    /** 把日志按"本地日期"聚合成连续 [days] 天，返回从旧到新的列表（含没有记录的空白天）。 */
    fun daily(
        logs: List<CheckinLog>,
        zone: ZoneId,
        todayEpochDay: Long,
        days: Int
    ): List<DayCount> {
        if (days <= 0) return emptyList()
        val start = todayEpochDay - (days - 1)
        val buckets = HashMap<Long, IntArray>()
        logs.forEach { log ->
            val day = Instant.ofEpochMilli(log.ts).atZone(zone).toLocalDate().toEpochDay()
            if (day in start..todayEpochDay) {
                val cell = buckets.getOrPut(day) { IntArray(2) }
                cell[1] += 1
                if (isDone(log.status)) cell[0] += 1
            }
        }
        return (start..todayEpochDay).map { day ->
            val cell = buckets[day] ?: IntArray(2)
            DayCount(day, cell[0], cell[1])
        }
    }

    /** 严格连续的"有签到成功"的天数；今天还没签到时不立刻断签（从昨天往前数）。 */
    fun streakDays(logs: List<CheckinLog>, zone: ZoneId, todayEpochDay: Long): Int {
        val doneDays = logs.asSequence()
            .filter { isDone(it.status) }
            .map { Instant.ofEpochMilli(it.ts).atZone(zone).toLocalDate().toEpochDay() }
            .toHashSet()
        var cursor = todayEpochDay
        if (!doneDays.contains(cursor)) cursor -= 1
        var streak = 0
        while (doneDays.contains(cursor)) {
            streak += 1
            cursor -= 1
        }
        return streak
    }

    /** 今天已签成功的站点数（同一站点多条成功只算一次）。 */
    fun todayDoneSites(logs: List<CheckinLog>, zone: ZoneId, todayEpochDay: Long): Int =
        logs.asSequence()
            .filter { isDone(it.status) }
            .filter {
                Instant.ofEpochMilli(it.ts).atZone(zone).toLocalDate().toEpochDay() == todayEpochDay
            }
            .map { it.siteId }
            .toHashSet()
            .size

    /** 热力图色阶 0..4：0 无记录，1..4 按当天成功次数分档。 */
    fun level(done: Int): Int = when {
        done <= 0 -> 0
        done == 1 -> 1
        done == 2 -> 2
        done <= 4 -> 3
        else -> 4
    }
}
