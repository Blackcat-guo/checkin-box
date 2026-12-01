package com.checkinbox.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ClipboardRuleCodecTest {

    private val recorded = Rule(
        id = "recorded-glados.cloud",
        source = Rule.SOURCE_RECORDED,
        match = listOf("glados.cloud"),
        actions = listOf(RuleAction(ActionType.CLICK, "button.checkin"))
    )

    private fun wrap(json: String): String = ClipboardRuleCodec.PREFIX +
        Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray(Charsets.UTF_8))

    @Test
    fun roundtrip_keeps_rule_fields() {
        val decoded = ClipboardRuleCodec.decode(ClipboardRuleCodec.encode(recorded))
        assertNull(decoded.error)
        val rule = decoded.rule!!
        assertEquals("recorded-glados.cloud", rule.id)
        assertEquals(Rule.SOURCE_RECORDED, rule.source)
        assertEquals(listOf("glados.cloud"), rule.match)
        assertEquals(1, rule.actions.size)
        assertEquals(ActionType.CLICK, rule.actions[0].type)
        assertEquals("button.checkin", rule.actions[0].selector)
        assertEquals(15_000L, rule.timeoutMs)
    }

    @Test
    fun encode_uses_url_safe_prefix() {
        val encoded = ClipboardRuleCodec.encode(recorded)
        assertTrue(encoded.startsWith(ClipboardRuleCodec.PREFIX))
        assertTrue("base64url 不应出现 + / =", !encoded.contains("+") && !encoded.contains("/") && !encoded.contains("="))
        assertTrue("书签回传内容必须是一行", !encoded.contains("\n"))
    }

    @Test
    fun empty_clipboard_reports_empty() {
        val decoded = ClipboardRuleCodec.decode(null)
        assertNull(decoded.rule)
        assertEquals("剪贴板是空的", decoded.error)
        assertEquals("剪贴板是空的", ClipboardRuleCodec.decode("   ").error)
    }

    @Test
    fun text_without_prefix_reports_missing() {
        val decoded = ClipboardRuleCodec.decode("hello world")
        assertNull(decoded.rule)
        assertEquals("剪贴板里没有录制结果", decoded.error)
    }

    @Test
    fun oversized_text_is_rejected_before_decoding() {
        val huge = ClipboardRuleCodec.PREFIX + "A".repeat(ClipboardRuleCodec.MAX_CHARS)
        val decoded = ClipboardRuleCodec.decode(huge)
        assertNull(decoded.rule)
        assertEquals("内容太长，不像是录制结果", decoded.error)
    }

    @Test
    fun empty_payload_reports_empty_result() {
        val decoded = ClipboardRuleCodec.decode(ClipboardRuleCodec.PREFIX)
        assertNull(decoded.rule)
        assertEquals("录制结果是空的", decoded.error)
    }

    @Test
    fun broken_base64_reports_damaged() {
        val decoded = ClipboardRuleCodec.decode(ClipboardRuleCodec.PREFIX + "!!!!")
        assertNull(decoded.rule)
        assertEquals("录制结果已损坏，请在 Firefox 里重新录制", decoded.error)
    }

    @Test
    fun invalid_json_reports_validation_failure() {
        val decoded = ClipboardRuleCodec.decode(wrap("not a rule"))
        assertNull(decoded.rule)
        assertNotNull(decoded.error)
        assertTrue(decoded.error!!.startsWith("录制结果没通过校验：json"))
    }

    @Test
    fun rule_without_match_domain_reports_validation_failure() {
        val decoded = ClipboardRuleCodec.decode(wrap("""{"schema":1,"match":[],"actions":[{"type":"click","selector":"button"}]}"""))
        assertNull(decoded.rule)
        assertTrue(decoded.error!!.contains("match"))
    }

    @Test
    fun rule_carrying_cookie_is_rejected() {
        val decoded = ClipboardRuleCodec.decode(wrap("""{"schema":1,"match":["glados.cloud"],"cookie":"abc"}"""))
        assertNull(decoded.rule)
        assertTrue(decoded.error!!.contains("cookie"))
    }

    @Test
    fun decode_accepts_standard_base64_with_plus_and_slash() {
        // 用户可能从别处拷来标准 base64（含 + / =）；两种字母表只差三个符号，应当都能解。
        val standard = ClipboardRuleCodec.PREFIX +
            Base64.getEncoder().encodeToString("""{"schema":1,"match":["glados.cloud"],"actions":[{"type":"click","selector":"#a"}]}""".toByteArray(Charsets.UTF_8))
        val decoded = ClipboardRuleCodec.decode(standard)
        assertNull(decoded.error)
        assertEquals(listOf("glados.cloud"), decoded.rule!!.match)
    }

    @Test
    fun pasting_the_bookmarklet_source_reports_clear_hint() {
        // 书签脚本里含 "CBOX1:" 字面量；复制错了要给出方向，而不是「已损坏」。
        val decoded = ClipboardRuleCodec.decode(FirefoxBookmarkBuilder.bookmarklet())
        assertNull(decoded.rule)
        assertTrue(
            "错误信息应提示先到 Firefox 里点一下：" + decoded.error,
            decoded.error!!.contains("书签代码")
        )
    }

    @Test
    fun decode_tolerates_surrounding_text_and_newlines() {
        val encoded = ClipboardRuleCodec.encode(recorded)
        val decoded = ClipboardRuleCodec.decode("抄错了也没事\n" + encoded + "\n多余后缀")
        assertNull(decoded.error)
        assertEquals(listOf("glados.cloud"), decoded.rule!!.match)
    }
}
