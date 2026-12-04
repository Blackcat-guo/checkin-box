package com.checkinbox.engine

import com.checkinbox.domain.LoginFlow

/**
 * 结果判定：只看页面文本 + 是否真的点到了东西。
 * 判定顺序 already → success → needLogin → (登录页特征) → clicked → else：
 * 站点常在页脚常驻"请登录"文案，先判成功类关键词可以避免把已成功的签到误判成需要登录；
 * 命中 needLogin 关键词或明确登录失败提示（LoginFlow.detectLoginHint）时，
 * 即使已经点过元素也判 NEED_LOGIN——让重试策略停下来请用户去登录，而不是反复试。
 */
object ResultJudge {

    fun judge(text: String, spec: ResultSpec = ResultSpec(), clicked: Boolean = true): CheckinResult {
        val body = text.lowercase()
        fun hit(words: List<String>) = words.any { it.isNotBlank() && body.contains(it.lowercase()) }

        return when {
            hit(spec.already) -> CheckinResult.Already()
            hit(spec.success) -> CheckinResult.Success()
            hit(spec.needLogin) -> CheckinResult.NeedLogin("页面提示需要登录")
            else -> {
                // 页面明确显示需要登录/登录失败/验证码/2FA → 判 NEED_LOGIN，
                // 优先于 clicked，避免把"登录页特征 + 已点过"误判成 UNKNOWN。
                val hint = LoginFlow.detectLoginHint(text)
                when {
                    hint != null -> CheckinResult.NeedLogin(hint)
                    clicked -> CheckinResult.Unknown("已执行点击，但没识别到明确的结果文案")
                    else -> CheckinResult.Failed("没有找到可点击的签到入口")
                }
            }
        }
    }
}
