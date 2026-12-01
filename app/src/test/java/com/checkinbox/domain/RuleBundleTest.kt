package com.checkinbox.domain

import com.checkinbox.engine.ActionType
import com.checkinbox.engine.Rule
import com.checkinbox.engine.RuleAction
import com.checkinbox.engine.RuleValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleBundleTest {

    private fun rule(domain: String, id: String = "r-" + domain): Rule =
        Rule(
            id = id,
            source = Rule.SOURCE_MANUAL,
            match = listOf(domain),
            actions = listOf(RuleAction(ActionType.CLICK, ".sign-in"))
        )

    @Test
    fun round_trips_multiple_rules() {
        val source = listOf(rule("glados.cloud"), rule("minekuai.cn"))
        val decoded = RuleBundle.decode(RuleBundle.encode(source))
        assertEquals(2, decoded.rules.size)
        assertTrue(decoded.errors.isEmpty())
        assertEquals(listOf("glados.cloud", "minekuai.cn"), decoded.rules.map { it.match.first() })
    }

    @Test
    fun accepts_single_rule_object_inside_bundle() {
        val one = RuleBundle.encodeOne(rule("example.com"))
        val decoded = RuleBundle.decode(one)
        assertEquals(1, decoded.rules.size)
    }

    @Test
    fun rejects_empty_and_garbage() {
        assertEquals("内容为空", RuleBundle.decode("   ").errors.first())
        assertEquals("不是合法的 JSON", RuleBundle.decode("{nope").errors.first())
        // 只有 schema 的对象会被当成"一条坏规则"逐条报错，而不是整包报错。
        val onlySchema = RuleBundle.decode("{\"schema\":1}")
        assertTrue(onlySchema.rules.isEmpty())
        assertTrue(onlySchema.errors.first().startsWith("第 1 条："))
    }

    @Test
    fun keeps_good_rules_and_reports_bad_ones() {
        // 域名里没有点 → RuleValidator 必然拒绝，验证"坏条目不影响好条目"。
        val poisoned = "{\"schema\":1,\"rules\":[{\"id\":\"bad\",\"match\":[\"localhost\"],\"actions\":[{\"type\":\"click\",\"selector\":\".sign\"}]},{\"id\":\"good\",\"match\":[\"ok.com\"],\"actions\":[{\"type\":\"click\",\"selector\":\".sign\"}]}]}"
        val decoded = RuleBundle.decode(poisoned)
        assertEquals(1, decoded.rules.size)
        assertEquals("good", decoded.rules.first().id)
        assertEquals(1, decoded.errors.size)
    }

    @Test
    fun rejects_cookie_bearing_rule() {
        val raw = "{\"schema\":1,\"rules\":[{\"id\":\"x\",\"match\":[\"ok.com\"],\"cookies\":\"a=b\"}]}"
        val decoded = RuleBundle.decode(raw)
        assertTrue(decoded.rules.isEmpty())
        assertTrue(decoded.errors.first().contains("cookies"))
    }

    @Test
    fun encode_one_is_valid_input_for_validator() {
        val encoded = RuleBundle.encodeOne(rule("ok.com"))
        assertTrue(RuleValidator.validate(encoded) is com.checkinbox.engine.RuleValidation.Ok)
        assertNotNull(RuleBundle.decodeOne(encoded))
        assertNull(RuleBundle.decodeOne("nope"))
    }
}