package com.checkinbox.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FirefoxBookmarkBuilderTest {

    private val bookmarklet = FirefoxBookmarkBuilder.bookmarklet()

    @Test
    fun bookmarklet_starts_with_javascript_scheme() {
        assertTrue(bookmarklet.startsWith("javascript:"))
        assertTrue(bookmarklet.length > FirefoxBookmarkBuilder.PREFIX.length + 200)
    }

    @Test
    fun bookmarklet_is_a_single_line() {
        assertFalse("书签 URL 里不能有换行", bookmarklet.contains("\n"))
        assertFalse(bookmarklet.contains("\r"))
    }

    @Test
    fun bookmarklet_fits_clipboard_rule_limit() {
        assertTrue(
            "书签代码必须远小于 8KB 回传上限",
            bookmarklet.length < ClipboardRuleCodec.MAX_CHARS
        )
    }

    @Test
    fun bookmarklet_avoids_apis_broken_in_fenix() {
        listOf("alert(", "confirm(", "prompt(", "window.open").forEach { banned ->
            assertFalse("Fenix bug 1811582：不能用 " + banned, bookmarklet.contains(banned))
        }
    }

    @Test
    fun bookmarklet_copies_cbox_prefixed_payload() {
        assertTrue(bookmarklet.contains(ClipboardRuleCodec.PREFIX))
        assertTrue(bookmarklet.contains("navigator.clipboard.writeText"))
        assertTrue(bookmarklet.contains("execCommand('copy')"))
    }

    @Test
    fun bookmarklet_emits_rule_schema_matching_engine() {
        assertTrue(bookmarklet.contains("schema:1"))
        assertTrue(bookmarklet.contains("source:'recorded'"))
        assertTrue(bookmarklet.contains("type:'click'"))
        assertTrue(bookmarklet.contains("location.hostname"))
        assertTrue(bookmarklet.contains("timeoutMs:15000"))
    }

    @Test
    fun bookmarklet_is_guarded_against_double_run() {
        assertTrue(bookmarklet.contains("__cboxRec"))
        assertTrue(bookmarklet.contains("Escape"))
    }

    @Test
    fun steps_are_non_empty_and_actionable() {
        val steps = FirefoxBookmarkBuilder.steps()
        assertEquals(5, steps.size)
        steps.forEach { assertTrue(it.isNotBlank()) }
        assertTrue(steps.last().contains("从剪贴板导入"))
    }
}
