package com.checkinbox.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeuristicScorerTest {

    @Test
    fun keyword_and_first_screen_wins() {
        val candidates = listOf(
            HeuristicScorer.Candidate("1", "登录", tag = "a", inFirstScreen = true),
            HeuristicScorer.Candidate("2", "每日签到", tag = "button", inFirstScreen = true, widthDp = 120f, heightDp = 40f),
            HeuristicScorer.Candidate("3", "签到", tag = "button", inFirstScreen = false)
        )
        val ranked = HeuristicScorer.scoreAll(candidates)
        assertEquals("2", ranked.first().candidate.key)
        assertTrue(ranked.first().score >= 60)
    }

    @Test
    fun nav_and_form_elements_are_filtered() {
        val candidates = listOf(
            HeuristicScorer.Candidate("1", "签到", inFirstScreen = true, insideNav = true),
            HeuristicScorer.Candidate("2", "签到", inFirstScreen = true, inForm = true),
            HeuristicScorer.Candidate("3", "签到", inFirstScreen = true)
        )
        val ranked = HeuristicScorer.scoreAll(candidates)
        assertEquals(listOf("3"), ranked.map { it.candidate.key })
    }

    @Test
    fun invisible_elements_are_ignored() {
        val ranked = HeuristicScorer.scoreAll(
            listOf(HeuristicScorer.Candidate("1", "签到", visible = false, inFirstScreen = true))
        )
        assertTrue(ranked.isEmpty())
    }

    @Test
    fun custom_keywords_override_defaults() {
        val ranked = HeuristicScorer.scoreAll(
            listOf(HeuristicScorer.Candidate("1", "collect points", inFirstScreen = true)),
            keywords = listOf("collect points")
        )
        assertEquals(60, ranked.first().score)
    }
}
