package com.checkinbox.domain

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object LogQuery {
    private val dayFormatter = DateTimeFormatter.ofPattern("M月d日")

    fun statusMatches(status: String, filter: String?): Boolean = filter == null || filter == status
    fun siteMatches(siteId: Long, filter: Long?): Boolean = filter == null || filter == siteId
    fun filterForLabel(label: String): String? = when (label) {
        "全部" -> null
        "成功" -> "SUCCESS"
        "已签" -> "ALREADY"
        "失败" -> "FAILED"
        "需登录" -> "NEED_LOGIN"
        "未知" -> "UNKNOWN"
        "跳过" -> "SKIPPED"
        else -> null
    }
    fun dayLabel(ts: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(ts).atZone(zone).toLocalDate().format(dayFormatter)

    fun groupByDay(
        logs: List<com.checkinbox.data.CheckinLog>,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<Pair<String, List<com.checkinbox.data.CheckinLog>>> {
        val groups = LinkedHashMap<String, MutableList<com.checkinbox.data.CheckinLog>>()
        for (log in logs) {
            groups.getOrPut(dayLabel(log.ts, zone)) { mutableListOf() }.add(log)
        }
        return groups.map { (label, items) -> label to items.toList() }
    }

    private fun csvCell(value: String): String {
        val needsQuote = value.contains(",") || value.contains("\"") ||
            value.contains("\n") || value.contains("\r")
        if (!needsQuote) return value
        return "\"" + value.replace("\"", "\"\"") + "\""
    }
    fun toCsv(logs: List<com.checkinbox.data.CheckinLog>, siteNames: Map<Long, String>, timeFormatter: (Long) -> String = { it.toString() }): String {
        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.append("时间,站点,结果,消息\n")
        for (log in logs) {
            val site = siteNames[log.siteId] ?: "已删除的站点"
            sb.append(csvCell(timeFormatter(log.ts))).append(',')
            sb.append(csvCell(site)).append(',')
            sb.append(csvCell(log.status)).append(',')
            sb.append(csvCell(log.message))
            sb.append('\n')
        }
        return sb.toString()
    }
}
