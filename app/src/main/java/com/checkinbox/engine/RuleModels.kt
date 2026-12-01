package com.checkinbox.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class ActionType {
    @SerialName("click") CLICK,
    @SerialName("wait") WAIT,
    @SerialName("readText") READ_TEXT,
    @SerialName("scroll") SCROLL,
    @SerialName("input") INPUT
}

@Serializable
data class RuleAction(
    val type: ActionType,
    val selector: String = "",
    val value: String = "",
    val ms: Long = 0,
    val optional: Boolean = false
)

@Serializable
data class LoginCheck(
    val urlPattern: String = "",
    val selectors: List<String> = emptyList()
)

@Serializable
data class ResultSpec(
    val success: List<String> = listOf("签到成功", "已签到"),
    val already: List<String> = listOf("今日已签到", "明天再来", "已经签到过"),
    val needLogin: List<String> = listOf("请登录", "登录已过期", "未登录")
)

@Serializable
data class Fallback(
    val autoDetect: Boolean = true,
    val keywords: List<String> = listOf("签到", "打卡", "领取", "check in", "checkin")
)

/**
 * 规则 v1。用户可录制、手写或直接粘贴 JSON 得到同一结构。
 * 规则里绝不允许保存 Cookie/token，校验层会拒绝这些字段。
 */
@Serializable
data class Rule(
    val schema: Int = 1,
    val id: String = "",
    val version: Int = 1,
    val updatedAt: Long = 0,
    val source: String = SOURCE_MANUAL,
    val match: List<String> = emptyList(),
    val loginCheck: LoginCheck = LoginCheck(),
    val actions: List<RuleAction> = emptyList(),
    val result: ResultSpec = ResultSpec(),
    val fallback: Fallback = Fallback(),
    val timeoutMs: Long = 15_000
) {
    companion object {
        const val SCHEMA = 1
        const val SOURCE_BUILTIN = "builtin"
        const val SOURCE_RECORDED = "recorded"
        const val SOURCE_MANUAL = "manual"
        const val SOURCE_IMPORTED = "imported"
        val SOURCES = setOf(SOURCE_BUILTIN, SOURCE_RECORDED, SOURCE_MANUAL, SOURCE_IMPORTED)
    }
}
