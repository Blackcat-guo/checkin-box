package com.checkinbox.engine

/** 页面处于「等结果」的哪一类。都不命中时为 null。 */
enum class WaitKind {
    /** 站点还在处理（排队、加载、异步出结果）——结果未知，可以再等等。 */
    WAITING,

    /** 站点要求人工验证（滑块、点选）——必须用户动手，不绕过。 */
    VERIFY,
}

/**
 * 验证/等待文案识别（R11）：把「正在处理」与「登录失效」分开。
 *
 * 之前这些页面一律落到 UNKNOWN 或 NEED_LOGIN，用户看不出该怎么办。
 * 现在给两类可操作提示：WAITING 说明还在跑，VERIFY 说明需要人来。
 *
 * 判定顺序上由调用方保证：先判成功/已签/登录特征，再问这里。
 * 因为站点页脚常驻「请登录」，登录特征更具体，必须优先。
 */
object WaitHint {

    /** 人机验证类：命中就判 NEED_LOGIN 并指引「继续签到」。 */
    private val VERIFY_WORDS = listOf(
        "人机验证",
        "安全验证",
        "滑动验证",
        "拖动滑块",
        "点击验证",
        "captcha",
        "recaptcha",
        "cloudflare",
        "turnstile",
    )

    /** 等待类：站点还在处理，判 UNKNOWN 并可重读。 */
    private val WAITING_WORDS = listOf(
        "正在验证",
        "验证中",
        "请稍候",
        "请稍后",
        "排队中",
        "正在排队",
        "处理中",
        "正在处理",
        "等待服务器",
        "请等待",
        "loading",
        "处理您的请求",
    )

    /**
     * 判定页面属于哪一类。VERIFY 优先：同一句里既说在处理又提人机验证时，
     * 「需要人来」比「再等等」更有用，先告诉用户动手。
     */
    fun kindOf(body: String): WaitKind? {
        if (body.isBlank()) return null
        val lower = body.lowercase()
        if (VERIFY_WORDS.any { lower.contains(it) }) return WaitKind.VERIFY
        if (WAITING_WORDS.any { lower.contains(it) }) return WaitKind.WAITING
        return null
    }

    /** 该类对应的中文提示（直接展示给用户）。 */
    fun hintText(kind: WaitKind): String = when (kind) {
        // 按钮文案要和界面上的一致：内置浏览器顶栏是「继续」。
        WaitKind.VERIFY -> "站点要求人机验证：在浏览器里完成验证后点「继续」重跑签到"
        WaitKind.WAITING -> "页面仍在处理（等待超时前未出结果）"
    }

    /**
     * 这条结果提示是不是「需要人过验证」。批量清单与详情页据此显示「继续」入口，
     * 用整句比对而不是 contains("验证")——登录失败提示里也常带「验证码」字样。
     */
    fun isVerifyHint(message: String?): Boolean = message == hintText(WaitKind.VERIFY)

    /** 命中时直接给出判定结果，未命中返回 null（调用方继续后面的判定分支）。 */
    fun resultOf(body: String): CheckinResult? = when (kindOf(body)) {
        WaitKind.VERIFY -> CheckinResult.NeedLogin(hintText(WaitKind.VERIFY))
        WaitKind.WAITING -> CheckinResult.Unknown(hintText(WaitKind.WAITING))
        null -> null
    }
}
