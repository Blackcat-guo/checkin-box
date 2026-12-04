package com.checkinbox.domain

/** 稳定性自检的可测部分：把环境事实收敛成一组结论。 */
data class SelfCheckItem(
    val title: String,
    val status: Status,
    val detail: String,
) {
    enum class Status { OK, WARN, FAIL }
}

object SelfCheck {

    data class Facts(
        val keystoreReady: Boolean,
        val webViewAvailable: Boolean,
        val notificationAllowed: Boolean,
        val scheduleEnabled: Boolean,
        val reportCount: Int,
        val versionName: String,
        val crashCount: Int = 0,
    )

    fun evaluate(facts: Facts): List<SelfCheckItem> = listOf(
        SelfCheckItem(
            title = "Cookie 加密密钥",
            status = if (facts.keystoreReady) SelfCheckItem.Status.OK else SelfCheckItem.Status.FAIL,
            detail = if (facts.keystoreReady) {
                "Keystore 中已有可用密钥，Cookie 会以密文保存。"
            } else {
                "密钥取不到，当前只能用内存密钥；重启后已保存的 Cookie 会读不出来，请重装或重登。"
            }
        ),
        SelfCheckItem(
            title = "内置浏览器",
            status = if (facts.webViewAvailable) SelfCheckItem.Status.OK else SelfCheckItem.Status.FAIL,
            detail = if (facts.webViewAvailable) {
                "WebView 可用，登录与签到走内置浏览器。"
            } else {
                "系统 WebView 不可用：请到系统设置里恢复/更新 Android System WebView。"
            }
        ),
        SelfCheckItem(
            title = "通知权限",
            status = if (facts.notificationAllowed) SelfCheckItem.Status.OK else SelfCheckItem.Status.WARN,
            detail = if (facts.notificationAllowed) {
                "签到结果会发一条汇总通知。"
            } else {
                "没给通知权限，签到仍会执行，但看不到结果通知。"
            }
        ),
        SelfCheckItem(
            title = "定时签到",
            status = if (facts.scheduleEnabled) SelfCheckItem.Status.OK else SelfCheckItem.Status.WARN,
            detail = if (facts.scheduleEnabled) {
                "已开启每日定时；Doze 下可能晚几分钟，属正常。"
            } else {
                "未开启每日定时，需要手动点「现在跑一次」。"
            }
        ),
        SelfCheckItem(
            title = "诊断记录",
            status = if (facts.crashCount > 0) SelfCheckItem.Status.WARN else SelfCheckItem.Status.OK,
            detail = buildString {
                append("本机已留存 ")
                append(facts.reportCount)
                append(" 份诊断记录")
                if (facts.crashCount > 0) {
                    append("，其中 ")
                    append(facts.crashCount)
                    append(" 份是崩溃记录，建议复制内容反馈")
                }
                append("。")
            }
        ),
        SelfCheckItem(
            title = "版本",
            status = SelfCheckItem.Status.OK,
            detail = "签到盒 " + facts.versionName + "（诊断记录不含 Cookie 与口令）"
        ),
    )

    /** 有问题需要看一眼的条数。 */
    fun problems(items: List<SelfCheckItem>): Int =
        items.count { it.status != SelfCheckItem.Status.OK }
}
