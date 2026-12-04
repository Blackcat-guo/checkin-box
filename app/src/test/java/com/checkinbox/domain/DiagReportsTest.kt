package com.checkinbox.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class DiagReportsTest {
    @Test
    fun kindFromName_extractsKind() {
        assertEquals("crash", DiagReports.kindFromName("checkinbox-crash-20261205-001234.txt"))
        assertEquals("stall", DiagReports.kindFromName("checkinbox-stall-20261205-001234.txt"))
        assertEquals("webview", DiagReports.kindFromName("checkinbox-webview-20261205-001234.txt"))
        assertEquals("unknown", DiagReports.kindFromName("foo.txt"))
    }

    @Test
    fun summarize_prefersEventLine() {
        val content = "签到盒诊断记录（webview）\n时间：2026-12-05\n事件：WebView 起不来\n\nstack..."
        assertEquals("事件：WebView 起不来", DiagReports.summarize(content))
    }

    @Test
    fun summarize_fallsBackToFirstLine() {
        val content = "first line here\nsecond"
        assertEquals("first line here", DiagReports.summarize(content))
    }

    @Test
    fun scrub_dropsSensitiveLines() {
        val content = "safe line\nCookie: abc=def\nanother safe"
        assertEquals("safe line\nanother safe", DiagReports.scrub(content))
        assertEquals("safe line", DiagReports.summarize(content))
    }

    @Test
    fun recentReports_sortedByMtime_desc() {
        val snaps = listOf(
            DiagReports.FileSnapshot("a.txt", 10, 100L, "x"),
            DiagReports.FileSnapshot("b.txt", 20, 200L, "y"),
            DiagReports.FileSnapshot("c.txt", 30, 50L, "z"),
        )
        val out = DiagReports.recentReports(snaps, limit = 2)
        assertEquals(2, out.size)
        assertEquals("b.txt", out[0].name)
        assertEquals("a.txt", out[1].name)
    }
}
