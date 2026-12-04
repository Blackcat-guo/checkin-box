package com.checkinbox.domain

import java.io.File

/**
 * 稳定性自检页的纯函数部分：诊断报告文件名/摘要/脱敏。
 *
 * 与 CrashLogger 解耦，便于 JVM 单测。
 */
data class DiagReportEntry(
    val name: String,
    val kind: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
    val summary: String,
)

object DiagReports {

    const val REPORT_PREFIX = "checkinbox-"
    const val CRASH_PREFIX = "checkinbox-crash-"

    /** 从文件名推出 kind：checkinbox-<kind>-yyyyMMdd-HHmmss.txt -> <kind>。 */
    fun kindFromName(name: String): String {
        if (!name.startsWith(REPORT_PREFIX) || !name.endsWith(".txt")) return "unknown"
        val body = name.removePrefix(REPORT_PREFIX).removeSuffix(".txt")
        // 末尾时间戳固定 15 字符（yyyyMMdd-HHmmss）
        val tsLen = 15
        if (body.length <= tsLen) return body
        val kind = body.substring(0, body.length - tsLen - 1) // drop trailing '-'
        return kind.ifBlank { "unknown" }
    }

    /** 对摘要做脱敏：移除 cookie/token/authorization/password 相关片段。 */
    fun scrub(text: String): String {
        var out = text
        val sensitive = listOf("cookie", "token", "authorization", "password", "passwd", "secret")
        // 逐行过滤含敏感词的行
        out = out.lines().filterNot { line ->
            val lower = line.lowercase()
            sensitive.any { lower.contains(it) }
        }.joinToString("\n")
        return out
    }

    /** 从文件内容提取摘要：优先「事件：」行，否则首行；截断到 120 字。 */
    fun summarize(content: String): String {
        val lines = content.lines().map { it.trim() }.filter { it.isNotBlank() }
        val eventLine = lines.firstOrNull { it.startsWith("事件：") || it.startsWith("事件:") }
        val picked = eventLine ?: lines.firstOrNull() ?: ""
        val cleaned = scrub(picked)
        return if (cleaned.length > 120) cleaned.take(120) + "…" else cleaned
    }

    /**
     * 从文件快照列表构造报告条目，按 mtime 降序，最多 limit 条。
     * @param snapshots name/size/mtime/content
     */
    data class FileSnapshot(
        val name: String,
        val sizeBytes: Long,
        val modifiedAt: Long,
        val content: String,
    )

    fun recentReports(snapshots: List<FileSnapshot>, limit: Int = 20): List<DiagReportEntry> {
        return snapshots
            .sortedByDescending { it.modifiedAt }
            .take(limit.coerceIn(1, 100))
            .map { s ->
                DiagReportEntry(
                    name = s.name,
                    kind = kindFromName(s.name),
                    sizeBytes = s.sizeBytes,
                    modifiedAt = s.modifiedAt,
                    summary = summarize(s.content),
                )
            }
    }
}
