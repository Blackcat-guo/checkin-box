package com.checkinbox.engine

import com.checkinbox.domain.SettlePolicy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleValidatorTest {

    private val validJson = """
        {
          "schema": 1,
          "id": "glados",
          "version": 1,
          "source": "manual",
          "match": ["glados.cloud"],
          "actions": [
            { "type": "click", "selector": "button.checkin" },
            { "type": "wait", "ms": 1500 }
          ],
          "timeoutMs": 15000
        }
    """.trimIndent()

    @Test
    fun accepts_valid_rule() {
        val result = RuleValidator.validate(validJson)
        assertTrue(result is RuleValidation.Ok)
    }

    @Test
    fun rejects_empty_text() {
        val result = RuleValidator.validate("   ")
        assertTrue(result is RuleValidation.Invalid)
    }

    @Test
    fun rejects_broken_json() {
        val result = RuleValidator.validate("{not json}")
        assertTrue(result is RuleValidation.Invalid)
        val errors = (result as RuleValidation.Invalid).errors
        assertEquals("json", errors.first().field)
    }

    @Test
    fun rejects_rule_without_match_domain() {
        val rule = Rule(match = emptyList(), actions = listOf(RuleAction(ActionType.CLICK, "button")))
        val result = RuleValidator.validate(rule)
        assertTrue(result is RuleValidation.Invalid)
        assertTrue((result as RuleValidation.Invalid).errors.any { it.field == "match" })
    }

    @Test
    fun rejects_bad_domain() {
        val rule = Rule(match = listOf("not a domain"), actions = listOf(RuleAction(ActionType.CLICK, "button")))
        val result = RuleValidator.validate(rule)
        assertTrue(result is RuleValidation.Invalid)
        assertTrue((result as RuleValidation.Invalid).errors.any { it.field.startsWith("match") })
    }

    @Test
    fun rejects_click_without_selector() {
        val rule = Rule(match = listOf("a.com"), actions = listOf(RuleAction(ActionType.CLICK, "")))
        val result = RuleValidator.validate(rule)
        assertTrue(result is RuleValidation.Invalid)
        assertTrue((result as RuleValidation.Invalid).errors.any { it.field == "actions[0].selector" })
    }

    @Test
    fun rejects_wait_out_of_range() {
        val rule = Rule(
            match = listOf("a.com"),
            actions = listOf(RuleAction(ActionType.WAIT, ms = 90_000))
        )
        val result = RuleValidator.validate(rule)
        assertTrue(result is RuleValidation.Invalid)
    }

    @Test
    fun rejects_rule_carrying_cookie() {
        val sneaky = """{"schema":1,"match":["a.com"],"cookie":"sid=abc",
            "actions":[{"type":"click","selector":"button"}]}"""
        val result = RuleValidator.validate(sneaky)
        assertTrue(result is RuleValidation.Invalid)
        assertTrue((result as RuleValidation.Invalid).errors.any { it.message.contains("cookie") })
    }

    @Test
    fun round_trip_encode_decode() {
        val rule = Rule(
            match = listOf("minekuai.cn"),
            actions = listOf(RuleAction(ActionType.CLICK, "#checkin"))
        )
        val encoded = RuleValidator.encode(rule)
        val again = RuleValidator.validate(encoded)
        assertTrue(again is RuleValidation.Ok)
        assertEquals(rule.match, (again as RuleValidation.Ok).rule.match)
    }
    @Test
    fun rejects_settle_attempts_out_of_range() {
        val rule = Rule(
            match = listOf("a.com"),
            actions = listOf(RuleAction(ActionType.CLICK, "button")),
            settle = SettleSpec(attempts = SettlePolicy.MAX_ATTEMPTS + 1, intervalMs = 0)
        )
        val result = RuleValidator.validate(rule)
        assertTrue(result is RuleValidation.Invalid)
        assertTrue((result as RuleValidation.Invalid).errors.any { it.field == "settle.attempts" })
    }

    @Test
    fun rejects_settle_interval_out_of_range() {
        val rule = Rule(
            match = listOf("a.com"),
            actions = listOf(RuleAction(ActionType.CLICK, "button")),
            settle = SettleSpec(attempts = 1, intervalMs = SettlePolicy.MAX_INTERVAL_MS + 1)
        )
        val result = RuleValidator.validate(rule)
        assertTrue(result is RuleValidation.Invalid)
        assertTrue((result as RuleValidation.Invalid).errors.any { it.field == "settle.intervalMs" })
    }
}
