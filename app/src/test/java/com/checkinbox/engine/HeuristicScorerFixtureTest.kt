package com.checkinbox.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R8-A 离线回归基准：用 app/src/test/resources/heuristic-fixtures.json 里
 * 取自真实站点结构的候选集，锁定"启发式到底会点哪个元素"。
 * 改打分规则必须先让这里全绿，避免识别命中率悄悄回退。
 */
class HeuristicScorerFixtureTest {

    @Serializable
    private data class FixtureCandidate(
        val key: String,
        val text: String,
        val tag: String = "",
        val visible: Boolean = true,
        val inFirstScreen: Boolean = false,
        val widthDp: Float = 0f,
        val heightDp: Float = 0f,
        val iconLike: Boolean = false,
        val inForm: Boolean = false,
        val insideNav: Boolean = false
    ) {
        fun toCandidate() = HeuristicScorer.Candidate(
            key = key,
            text = text,
            tag = tag,
            visible = visible,
            inFirstScreen = inFirstScreen,
            widthDp = widthDp,
            heightDp = heightDp,
            iconLike = iconLike,
            inForm = inForm,
            insideNav = insideNav
        )
    }

    @Serializable
    private data class Fixture(
        val site: String,
        val note: String = "",
        val expectKey: String? = null,
        val candidates: List<FixtureCandidate>
    )

    private fun loadFixtures(): List<Fixture> {
        val stream = javaClass.classLoader?.getResourceAsStream("heuristic-fixtures.json")
            ?: error("缺少测试资源 heuristic-fixtures.json")
        val text = stream.bufferedReader().use { it.readText() }
        return Json { ignoreUnknownKeys = true }.decodeFromString(text)
    }

    @Test
    fun fixture_file_is_not_empty() {
        val fixtures = loadFixtures()
        assertTrue("fixture 至少要覆盖 6 个真实场景，当前 " + fixtures.size, fixtures.size >= 6)
        assertTrue("每个 fixture 都要有候选集", fixtures.all { it.candidates.isNotEmpty() })
    }

    @Test
    fun every_fixture_ranks_expected_entry_first() {
        val failures = mutableListOf<String>()
        for (fixture in loadFixtures()) {
            val ranked = HeuristicScorer.scoreAll(fixture.candidates.map { it.toCandidate() })
            val actual = ranked.firstOrNull()?.candidate?.key
            if (actual != fixture.expectKey) {
                failures += fixture.site + " 期望=" + fixture.expectKey + " 实际=" + actual
            }
        }
        assertTrue("启发式首选与基准不符：" + failures.joinToString("；"), failures.isEmpty())
    }

    @Test
    fun ranking_is_strictly_descending() {
        for (fixture in loadFixtures()) {
            val scores = HeuristicScorer.scoreAll(fixture.candidates.map { it.toCandidate() }).map { it.score }
            assertEquals(fixture.site + " 分数应降序且不含 0 分候选", scores.sortedDescending(), scores)
            assertTrue(fixture.site + " 不应出现 0 分候选", scores.none { it == 0 })
        }
    }

    @Test
    fun already_done_page_has_no_actionable_entry() {
        val fixture = loadFixtures().first { it.site == "glados.cloud/console" }
        val ranked = HeuristicScorer.scoreAll(fixture.candidates.map { it.toCandidate() })
        assertTrue("已签到页面不应给出可点入口，实际=" + ranked.map { it.candidate.key }, ranked.isEmpty())
    }
}
