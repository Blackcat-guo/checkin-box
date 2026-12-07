package com.checkinbox.engine

import com.checkinbox.domain.LoginFlow

/**
 * 结果判定：只看页面文本 + 是否真的点到了东西。
 * 判定顺序 already → success → needLogin → (登录页特征) → (等待/验证特征) → clicked → else：
 * 站点常在页脚常驻"请登录"文案，先判成功类关键词可以避免把已成功的签到误判成需要登录；
 * 命中 needLogin 关键词或明确登录失败提示（LoginFlow.detectLoginHint）时，
 * 即使已经点过元素也判 NEED_LOGIN——让重试策略停下来请用户去登录，而不是反复试。
 *
 * 等待/验证特征（WaitHint）分两种情况对待：
 * - VERIFY（人机验证/滑块/captcha）：站点要求用户动手，判 NEED_LOGIN 并给可操作提示，
 *   与是否点击过无关——"需要人动手"比"没找到入口"更接近事实。
 * - WAITING（处理中/排队中/loading）：只在真的点过之后才算数。页脚常驻"正在加载"
 *   很常见，若未点击也按等待处理，会把"没找到签到入口"误判成 UNKNOWN。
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
                val wait = WaitHint.resultOf(text)
                when {
                    hint != null -> CheckinResult.NeedLogin(hint)
                    wait is CheckinResult.NeedLogin -> wait
                    clicked && wait != null -> wait
                    clicked -> CheckinResult.Unknown("已执行点击，但没识别到明确的结果文案")
                    else -> CheckinResult.Failed("没有找到可点击的签到入口")
                }
            }
        }
    }
}
