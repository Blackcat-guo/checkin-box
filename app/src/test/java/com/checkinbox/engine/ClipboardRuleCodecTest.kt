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

    // 下面这段是 FirefoxBookmarkBuilder 的 SCRIPT 在 node vm 里真实跑出来的 base64url 载荷
    // （719 字符，mod 4 = 3，纯 [A-Za-z0-9_-]），不是手写的测试样本。
    private val REAL_BODY: String =
        "eyJzY2hlbWEiOjEsImlkIjoicmVjb3JkZWQtZ2xhZG9zLmNsb3VkIiwidmVyc2lvbiI6MSwidXBkYXRlZEF0IjoxNzk2" +
        "MTQ1ODQ4MjkxLCJzb3VyY2UiOiJyZWNvcmRlZCIsIm1hdGNoIjpbImdsYWRvcy5jbG91ZCJdLCJsb2dpbkNoZWNrIjp7" +
        "InVybFBhdHRlcm4iOiIiLCJzZWxlY3RvcnMiOltdfSwiYWN0aW9ucyI6W3sidHlwZSI6ImNsaWNrIiwic2VsZWN0b3Ii" +
        "OiIjY2hlY2tpbi1idG4iLCJ2YWx1ZSI6IiIsIm1zIjowLCJvcHRpb25hbCI6ZmFsc2V9XSwicmVzdWx0Ijp7InN1Y2Nl" +
        "c3MiOlsi562-5Yiw5oiQ5YqfIiwi5bey562-5YiwIl0sImFscmVhZHkiOlsi5LuK5pel5bey562-5YiwIiwi5piO5aSp" +
        "5YaN5p2lIiwi5bey57uP562-5Yiw6L-HIl0sIm5lZWRMb2dpbiI6WyLor7fnmbvlvZUiLCLnmbvlvZXlt7Lov4fmnJ8i" +
        "LCLmnKrnmbvlvZUiXX0sImZhbGxiYWNrIjp7ImF1dG9EZXRlY3QiOnRydWUsImtleXdvcmRzIjpbIuetvuWIsCIsIuaJ" +
        "k-WNoSIsIumihuWPliIsImNoZWNrIGluIiwiY2hlY2tpbiJdfSwidGltZW91dE1zIjoxNTAwMH0"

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
    fun payload_with_illegal_characters_reports_them() {
        val decoded = ClipboardRuleCodec.decode(ClipboardRuleCodec.PREFIX + "!!!!")
        assertNull(decoded.rule)
        assertTrue(
            "非法字符要指名道姓，不能笼统说「已损坏」：" + decoded.error,
            decoded.error!!.contains("不属于录制结果") && decoded.error!!.contains("!")
        )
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

    // ---- 真机链路：书签真实产出 + 剪贴板往返中的各种污染 ----

    @Test
    fun encode_reproduces_real_firefox_payload_byte_for_byte() {
        // 书签的 mk() 与 Rule 的字段顺序一致；encodeDefaults=true 后应逐字节相同。
        // 这条一旦挂掉，说明编码端和 Firefox 书签已经对不上，真机必然导不进来。
        val rule = Rule(
            id = "recorded-glados.cloud",
            version = 1,
            updatedAt = 1_796_145_848_291L,
            source = Rule.SOURCE_RECORDED,
            match = listOf("glados.cloud"),
            loginCheck = LoginCheck(),
            actions = listOf(RuleAction(ActionType.CLICK, "#checkin-btn")),
            result = ResultSpec(),
            fallback = Fallback(),
            timeoutMs = 15_000L
        )
        assertEquals(ClipboardRuleCodec.PREFIX + REAL_BODY, ClipboardRuleCodec.encode(rule))
    }

    @Test
    fun real_firefox_payload_decodes() {
        val decoded = ClipboardRuleCodec.decode(ClipboardRuleCodec.PREFIX + REAL_BODY)
        assertNull("真实载荷不应报错：" + decoded.error, decoded.error)
        val rule = decoded.rule!!
        assertEquals("recorded-glados.cloud", rule.id)
        assertEquals(Rule.SOURCE_RECORDED, rule.source)
        assertEquals(listOf("glados.cloud"), rule.match)
        assertEquals("#checkin-btn", rule.actions[0].selector)
    }

    @Test
    fun payload_with_zero_width_space_decodes() {
        // 聊天软件/输入法常塞零宽字符；用户看不到，但会让 base64 解码直接抛异常。
        val dirty = ClipboardRuleCodec.PREFIX + REAL_BODY.substring(0, 120) +
            "\u200B" + REAL_BODY.substring(120)
        val decoded = ClipboardRuleCodec.decode(dirty)
        assertNull("零宽空格应当被忽略：" + decoded.error, decoded.error)
        assertEquals(listOf("glados.cloud"), decoded.rule!!.match)
    }

    @Test
    fun payload_with_non_breaking_space_decodes() {
        val dirty = ClipboardRuleCodec.PREFIX + REAL_BODY.substring(0, 200) +
            "\u00A0" + REAL_BODY.substring(200)
        val decoded = ClipboardRuleCodec.decode(dirty)
        assertNull("不换行空格应当被忽略：" + decoded.error, decoded.error)
        assertEquals(listOf("glados.cloud"), decoded.rule!!.match)
    }

    @Test
    fun payload_wrapped_across_lines_decodes() {
        // 从聊天窗口复制时长载荷会被软换行拆开（还可能带 \r\n）。
        val wrapped = ClipboardRuleCodec.PREFIX +
            REAL_BODY.substring(0, 300) + "\n" +
            REAL_BODY.substring(300, 500) + "\r\n" +
            REAL_BODY.substring(500)
        val decoded = ClipboardRuleCodec.decode(wrapped)
        assertNull("被换行拆开的载荷应当能拼回去：" + decoded.error, decoded.error)
        assertEquals("#checkin-btn", decoded.rule!!.actions[0].selector)
    }

    @Test
    fun payload_with_fullwidth_letters_decodes() {
        // 中文输入法全角状态下粘贴，字母数字会变成全角字符。
        val fullwidth = ClipboardRuleCodec.PREFIX + REAL_BODY.substring(0, 100).map { c ->
            if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9') (c.code + 0xFEE0).toChar() else c
        }.joinToString("") + REAL_BODY.substring(100)
        val decoded = ClipboardRuleCodec.decode(fullwidth)
        assertNull("全角字母数字应当还原：" + decoded.error, decoded.error)
        assertEquals(listOf("glados.cloud"), decoded.rule!!.match)
    }

    @Test
    fun truncated_payload_reports_incomplete() {
        // 只复制到一部分：长度 mod 4 == 1 是 base64 无法解码的确定特征。
        val truncated = ClipboardRuleCodec.PREFIX + REAL_BODY.substring(0, 401)
        val decoded = ClipboardRuleCodec.decode(truncated)
        assertNull(decoded.rule)
        assertTrue(
            "截断要说「没复制全」，而不是「已损坏」：" + decoded.error,
            decoded.error!!.contains("少了一截")
        )
    }

    @Test
    fun non_text_payload_reports_not_text() {
        // 解出来不是合法 UTF-8：旧代码用 String(bytes, UTF_8) 不会抛，只会变成 U+FFFD，
        // 于是错误被拖到 JSON 解析那一层，用户看到的仍是莫名其妙的校验失败。
        val binary = ClipboardRuleCodec.PREFIX +
            Base64.getUrlEncoder().withoutPadding().encodeToString(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
        val decoded = ClipboardRuleCodec.decode(binary)
        assertNull(decoded.rule)
        assertTrue(
            "非文本要给「不是文本」：" + decoded.error,
            decoded.error!!.contains("不是文本")
        )
    }

    @Test
    fun illegal_char_in_the_middle_is_reported_as_tampering() {
        // 载荷被从中间插进了东西：前半截解不出完整 JSON，后半截还是 base64url。
        // 这种情况要指向「被改过」，而不是让用户以为书签坏了。
        val tampered = ClipboardRuleCodec.PREFIX + REAL_BODY.substring(0, 120) +
            "\u3002" + REAL_BODY.substring(120)
        val decoded = ClipboardRuleCodec.decode(tampered)
        assertNull(decoded.rule)
        assertTrue(
            "中间被插入内容要说明是混进来的：" + decoded.error,
            decoded.error!!.contains("混进了") && decoded.error!!.contains("U+3002")
        )
    }

    @Test
    fun trailing_junk_after_payload_is_tolerated() {
        // 载荷之后多粘了句号/说明文字，不该影响导入。
        val decoded = ClipboardRuleCodec.decode(
            ClipboardRuleCodec.PREFIX + REAL_BODY + "。这是签到按钮的规则"
        )
        assertNull("尾部多余文字应当被忽略：" + decoded.error, decoded.error)
        assertEquals(listOf("glados.cloud"), decoded.rule!!.match)
    }
}