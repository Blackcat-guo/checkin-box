package com.checkinbox.engine

/**
 * L2 启发式的打分核心（纯函数，便于单测）。
 * 由注入 JS 收集可见可点元素，这里按"关键词 + 位置 + 尺寸 + 图标 + 父容器"排序。
 */
object HeuristicScorer {

    data class Candidate(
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
    )

    data class Scored(val candidate: Candidate, val score: Int)

    private val defaultKeywords = listOf("签到", "打卡", "领取", "check in", "checkin", "daily", "每日")

    fun scoreAll(
        candidates: List<Candidate>,
        keywords: List<String> = defaultKeywords
    ): List<Scored> = candidates
        .asSequence()
        .filter { it.visible && !it.insideNav && !it.inForm }
        .map { Scored(it, score(it, keywords)) }
        .filter { it.score > 0 }
        .sortedByDescending { it.score }
        .toList()

    fun score(candidate: Candidate, keywords: List<String> = defaultKeywords): Int {
        var score = 0
        val text = candidate.text.lowercase()
        if (keywords.any { text.contains(it.lowercase()) }) score += 40
        if (candidate.inFirstScreen) score += 20
        if (candidate.widthDp in 40f..320f && candidate.heightDp in 20f..120f) score += 10
        if (candidate.iconLike) score += 10
        if (candidate.inForm) score -= 30
        if (candidate.insideNav) score -= 40
        return score
    }
}
