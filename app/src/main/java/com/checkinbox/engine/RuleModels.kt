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
 * 第三方登录按钮：provider 是来源标识（github/google/linuxdo…），
 * label 给人看，selector 是点了就等于「用这个方式登录」的元素。
 * 只描述"点哪里"，不携带任何凭据。
 */
@Serializable
data class OAuthButton(
    val provider: String = "",
    val label: String = "",
    val selector: String = ""
)

/**
 * 登录方式描述（可选）。有了它，账号密码登录可以在 WebView 里自动填表；
 * 没有就退回人工：用户在内置浏览器里自己登，App 只负责抓 Cookie。
 *
 * 注意这里存的是**选择器**，不是凭据本身——密码只在内存里活一次，永不进规则、永不落库。
 */
@Serializable
data class LoginSpec(
    val usernameSelector: String = "",
    val passwordSelector: String = "",
    val submitSelector: String = "",
    val oauthButtons: List<OAuthButton> = emptyList()
) {
    /** 三件套齐全才算"能自动填表"，缺一个就退回人工登录。 */
    fun canAutoFill(): Boolean =
        usernameSelector.isNotBlank() && passwordSelector.isNotBlank() && submitSelector.isNotBlank()

    fun isEmpty(): Boolean =
        usernameSelector.isBlank() && passwordSelector.isBlank() && submitSelector.isBlank() && oauthButtons.isEmpty()
}

/**
 * 等待重读窗口（规则级覆盖，R11）。
 *
 * 有些站点点完签到要等几秒前端才渲染结论，或者先显示"正在验证/排队中"。
 * 这类站点在规则里声明 attempts/intervalMs，引擎在判定为 UNKNOWN 时按间隔重读页面文本；
 * 一旦读到确定结果（成功/已签/需登录/失败）立即结束，不做固定时长的死等。
 *
 * 缺省（规则里不写这个字段）表示用默认窗口：3 次 × 2 秒（见 domain.SettlePolicy）。
 * 要彻底关掉等待，显式写 attempts = 0 或 intervalMs = 0——老规则导出的 JSON 不带该字段，
 * 行为从"只判一次"变成"最多多等 6 秒"，这是 R11 有意改的：异步出结果的站点占多数。
 * 上限由 domain.SettlePolicy 统一收敛，这里只存原始值。
 */
@Serializable
data class SettleSpec(
    /** 重读次数。0 = 不重读。 */
    val attempts: Int = 0,
    /** 两次重读之间的间隔（毫秒）。0 = 不重读（避免 0 间隔空转）。 */
    val intervalMs: Int = 0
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
    val timeoutMs: Long = 15_000,
    /** 可选：登录流程描述。缺省 null 表示纯人工登录，老规则不受影响。 */
    val loginSpec: LoginSpec? = null,
    /** 可选：等待重读窗口。缺省 = 默认 3 次 × 2 秒；写 attempts = 0 表示关掉等待。 */
    val settle: SettleSpec? = null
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
