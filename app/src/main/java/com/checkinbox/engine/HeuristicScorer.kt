package com.checkinbox.engine

/**
 * L2 启发式的打分核心（纯函数，便于单测）。
 * 由注入 JS 收集可见可点元素，这里按"关键词 + 位置 + 尺寸 + 图标 + 父容器"排序。
 *
 * R8-A 起在原有加分之外补了三类刹车，目标是"别点错、也别点已经签过的"：
 * 1. 已签到抑制——文案本身是「今日已签到 / 已完成」的，不给关键词分并倒扣，宁可不点；
 * 2. 负向词刹车——「登录 / 注册 / 续费 / 搜索」这类按钮长得像签到也不该点；
 * 3. 长文案降权——营销段落里出现「签到」不算入口（关键词只给一半分并倒扣）。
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

    /** 文案表示"今天已经签过了"，点它没有意义。 */
    private val alreadyKeywords = listOf("已签到", "已签", "已打卡", "已完成", "已领取", "已获得", "明天再来")

    /** 长得像签到、但点下去是另一件事的按钮。 */
    private val negativeKeywords = listOf(
        "登录", "注册", "退出", "注销", "返回", "首页", "搜索", "取消", "更多", "设置",
        "购买", "充值", "支付", "续费", "邀请", "客服", "下载", "分享", "忘记密码",
        "sign in", "log in", "sign out", "logout", "search", "cancel", "register", "buy"
    )

    const val KEYWORD_BONUS = 40
    const val LONG_TEXT_KEYWORD_BONUS = 20
    const val FIRST_SCREEN_BONUS = 20
    const val SIZE_BONUS = 10
    const val ICON_BONUS = 10
    const val SHORT_TEXT_BONUS = 10
    const val BUTTON_TAG_BONUS = 8
    const val LINK_TAG_BONUS = 3
    const val NEGATIVE_PENALTY = 40
    const val LONG_TEXT_PENALTY = 30
    const val ALREADY_DONE_PENALTY = 45
    const val FORM_PENALTY = 30
    const val NAV_PENALTY = 40

    /** 短到像按钮标签的长度上限。 */
    const val SHORT_TEXT_THRESHOLD = 8

    /** 超过这个长度就按"整段文案"处理，不当按钮标签对待。 */
    const val LONG_TEXT_THRESHOLD = 16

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
        val text = candidate.text.trim()
        val lower = text.lowercase()
        val hit = keywords.any { it.isNotBlank() && lower.contains(it.lowercase()) }
        val alreadyDone = alreadyKeywords.any { lower.contains(it) }
        val tooLong = text.length > LONG_TEXT_THRESHOLD
        val tag = candidate.tag.lowercase()

        var score = 0
        if (candidate.inFirstScreen) score += FIRST_SCREEN_BONUS
        if (candidate.widthDp in 40f..320f && candidate.heightDp in 20f..120f) score += SIZE_BONUS
        if (candidate.iconLike) score += ICON_BONUS

        if (!alreadyDone) {
            if (hit) score += if (tooLong) LONG_TEXT_KEYWORD_BONUS else KEYWORD_BONUS
            if (hit && text.length in 1..SHORT_TEXT_THRESHOLD) score += SHORT_TEXT_BONUS
            score += when (tag) {
                "button" -> BUTTON_TAG_BONUS
                "a" -> LINK_TAG_BONUS
                else -> 0
            }
        }

        if (alreadyDone) score -= ALREADY_DONE_PENALTY
        if (tooLong) score -= LONG_TEXT_PENALTY
        if (negativeKeywords.any { lower.contains(it) }) score -= NEGATIVE_PENALTY
        if (candidate.inForm) score -= FORM_PENALTY
        if (candidate.insideNav) score -= NAV_PENALTY
        return score
    }
}
