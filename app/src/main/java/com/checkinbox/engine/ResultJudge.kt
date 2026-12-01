package com.checkinbox.engine

/**
 * 结果判定：只看页面文本 + 是否真的点到了东西。
 * 判定顺序 already → success → needLogin：站点常在页脚常驻"请登录"文案，
 * 先判成功类关键词可以避免把已成功的签到误判成需要登录。
 */
object ResultJudge {

    fun judge(text: String, spec: ResultSpec = ResultSpec(), clicked: Boolean = true): CheckinResult {
        val body = text.lowercase()
        fun hit(words: List<String>) = words.any { it.isNotBlank() && body.contains(it.lowercase()) }

        return when {
            hit(spec.already) -> CheckinResult.Already()
            hit(spec.success) -> CheckinResult.Success()
            hit(spec.needLogin) -> CheckinResult.NeedLogin("页面提示需要登录")
            clicked -> CheckinResult.Unknown("已执行点击，但没识别到明确的结果文案")
            else -> CheckinResult.Failed("没有找到可点击的签到入口")
        }
    }
}
