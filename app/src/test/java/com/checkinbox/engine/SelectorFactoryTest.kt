package com.checkinbox.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SelectorFactoryTest {

    @Test
    fun prefers_id() {
        val selector = SelectorFactory.build(
            SelectorFactory.ElementInfo(tag = "button", id = "checkin", classes = listOf("btn"))
        )
        assertEquals("#checkin", selector)
    }

    @Test
    fun prefers_test_id_over_class() {
        val selector = SelectorFactory.build(
            SelectorFactory.ElementInfo(tag = "div", testId = "daily-checkin", classes = listOf("primary"))
        )
        assertTrue(selector.contains("data-testid"))
    }

    @Test
    fun skips_generated_css_class() {
        val selector = SelectorFactory.build(
            SelectorFactory.ElementInfo(tag = "span", classes = listOf("css-1x2y3z", "sign-btn"))
        )
        assertEquals("span.sign-btn", selector)
    }

    @Test
    fun falls_back_to_nth_of_type() {
        val selector = SelectorFactory.build(
            SelectorFactory.ElementInfo(tag = "li", index = 2)
        )
        assertEquals("li:nth-of-type(3)", selector)
    }

    @Test
    fun rejects_dangerous_selector() {
        assertTrue(!SelectorFactory.isSafe("javascript:alert(1)"))
        assertTrue(SelectorFactory.isSafe("#checkin"))
    }
}
