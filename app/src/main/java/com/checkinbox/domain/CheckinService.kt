package com.checkinbox.domain

import com.checkinbox.data.Account
import com.checkinbox.data.AccountDao
import com.checkinbox.data.CheckinLog
import com.checkinbox.data.CheckinStatus
import com.checkinbox.data.LogDao
import com.checkinbox.data.Site
import com.checkinbox.data.SiteDao
import com.checkinbox.engine.CheckinResult
import com.checkinbox.engine.CheckinRunner
import com.checkinbox.engine.Rule
import com.checkinbox.engine.RuleValidator
import com.checkinbox.engine.RuleValidation
import com.checkinbox.security.CookieCipher
import com.checkinbox.webview.BrowserController

/**
 * 单站签到的编排层：写回 Cookie → 取规则 → 执行 → 落库。
 * 只有这里知道"一次签到"由哪些步骤组成，UI 与引擎都不重复这段流程。
 */
class CheckinService(
    private val siteDao: SiteDao,
    private val accountDao: AccountDao,
    private val logDao: LogDao,
    private val cookieCipher: CookieCipher
) {

    /**
     * 执行一次签到并落库。reload=false 用于验证接力：复用已开好的页面会话，不重新加载。
     */
    suspend fun checkin(site: Site, browser: BrowserController, reload: Boolean = true): CheckinResult {
        val account = accountDao.bySite(site.id).firstOrNull { it.enabled }
        // 接力模式不写回 Cookie：用户刚在这个 WebView 里过完人机验证，会话里已经有最新的
        // Cookie（可能还带着验证票据），用库里那份旧的按名字覆盖回去会把刚拿到的状态冲掉。
        if (reload && account?.cookieCipher != null) {
            val cookie = runCatching { cookieCipher.decrypt(account.cookieCipher, site.id) }.getOrNull()
            if (!cookie.isNullOrBlank()) {
                browser.importCookies(site.url, cookie)
            }
        }

        val rule = site.ruleJson?.let { raw ->
            when (val parsed = RuleValidator.validate(raw)) {
                is RuleValidation.Ok -> parsed.rule
                is RuleValidation.Invalid -> {
                    return finish(site, account, CheckinResult.Failed(
                        "规则校验失败：" + parsed.errors.first().field + " " + parsed.errors.first().message
                    ))
                }
            }
        }

        val runner = CheckinRunner(browser)
        val result = runCatching { runner.run(site, rule, account, reload) }
            .getOrElse { CheckinResult.Failed(it.message ?: "执行异常") }

        if (account != null) {
            val now = System.currentTimeMillis()
            val success = result.status == CheckinStatus.SUCCESS || result.status == CheckinStatus.ALREADY
            accountDao.update(
                account.copy(
                    lastCheckinAt = if (success) now else account.lastCheckinAt,
                    totalCount = if (result.status == CheckinStatus.SUCCESS) account.totalCount + 1 else account.totalCount,
                    lastError = if (success) null else result.message.take(200)
                )
            )
        }
        return finish(site, account, result)
    }

    private suspend fun finish(site: Site, account: Account?, result: CheckinResult): CheckinResult {
        logDao.insert(
            CheckinLog(
                siteId = site.id,
                accountId = account?.id,
                status = result.status,
                message = result.message
            )
        )
        siteDao.update(site.copy(lastRunAt = System.currentTimeMillis(), lastStatus = result.status))
        return result
    }
}
