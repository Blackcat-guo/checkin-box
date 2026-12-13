package com.checkinbox.domain

import android.content.Context
import com.checkinbox.data.CheckinStatus
import com.checkinbox.data.Site
import com.checkinbox.data.SiteDao
import com.checkinbox.engine.CheckinResult
import com.checkinbox.engine.RetryPolicy
import com.checkinbox.engine.WaitHint
import com.checkinbox.webview.BrowserController
import com.checkinbox.webview.ProxyApplier
import com.checkinbox.webview.ProxyPlanGate
import com.checkinbox.webview.ProxyRoute
import com.checkinbox.webview.Route
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 一个站点的批量执行结果。 */
data class BatchItem(val siteId: Long, val name: String, val status: String, val message: String, val canResume: Boolean = false)

/** 批量进度：done/total 用于进度条，current 是正在跑的站点名。 */
data class BatchProgress(
    val done: Int,
    val total: Int,
    val current: String?,
    val items: List<BatchItem>
)

/**
 * 多站批量签到（DESIGN §11 R3）。
 *
 * 用自己创建的后台 WebView 依次跑，不打断用户当前页面；跑完即销毁。
 * 顺序执行而不是并发：同一个 CookieManager 下的并发站点会让 Cookie 互相干扰，
 * 而且很多站点的风控对同一 IP 的并发很敏感。
 */
class BatchCheckinRunner(
    private val context: Context,
    private val siteDao: SiteDao,
    private val service: CheckinService
) {

    /** 参与批量的站点：启用的，按用户排序。纯函数，单测可直接覆盖。 */
    fun plan(sites: List<Site>): List<Site> = sites.filter { it.enabled }

    suspend fun runAll(onProgress: (BatchProgress) -> Unit): List<BatchItem> {
        val sites = plan(siteDao.all())
        val items = mutableListOf<BatchItem>()
        if (sites.isEmpty()) {
            onProgress(BatchProgress(0, 0, null, items))
            return items
        }

        // 代理是**进程级**的一份配置（ProxyController 没有 per-WebView 的 API）：
        // 整批开始前按「全部站点 + 全局开关」算一次、应用一次（幂等），之后逐站只做判断，
        // 不再每站切换，也就不会出现中途把别的站点的代理状态改掉的情况。
        val gate = ProxyPlanGate.ensure(context)
        val proxySupported = ProxyApplier.isSupported()

        val browser = withContext(Dispatchers.Main) { BrowserController(context.applicationContext) }
        try {
            sites.forEachIndexed { index, site ->
                currentCoroutineContext().ensureActive()
                onProgress(BatchProgress(index, sites.size, site.name, items.toList()))

                // 该站点的理论走向：需要代理但代理不可用时明确跳过，绝不静默直连。
                val route = ProxyRoute.resolve(site.proxyMode, gate.enabled, gate.spec, proxySupported)
                if (route is Route.Unsupported) {
                    items += BatchItem(site.id, site.name, CheckinStatus.SKIPPED, route.reason)
                    onProgress(BatchProgress(index + 1, sites.size, null, items.toList()))
                    return@forEachIndexed
                }

                // 站内节奏：距上次签到不足最小间隔时直接跳过，不打扰站点也不浪费一次登录态。
                val paceSkip = PacePolicy.skipReason(
                    lastRunAt = site.lastRunAt,
                    minIntervalMinutes = PacePolicy.minIntervalMinutes(site.minIntervalMinutes),
                    now = System.currentTimeMillis()
                )
                if (paceSkip != null) {
                    items += BatchItem(site.id, site.name, CheckinStatus.SKIPPED, paceSkip)
                    onProgress(BatchProgress(index + 1, sites.size, null, items.toList()))
                    return@forEachIndexed
                }

                val result = checkinWithRetry(site, browser)
                items += BatchItem(
                    site.id, site.name, result.status, result.message,
                    // 只有「站点要人过验证」才给接力入口；登录失效要用户重新登录，不是同一个动作。
                    canResume = result is CheckinResult.NeedLogin && WaitHint.isVerifyHint(result.message)
                )
                onProgress(BatchProgress(index + 1, sites.size, null, items.toList()))
            }
        } finally {
            withContext(Dispatchers.Main) { runCatching { browser.destroy() } }
        }
        return items
    }

    private suspend fun checkinWithRetry(site: Site, browser: BrowserController): CheckinResult {
        var result = service.checkin(site, browser)
        var attempt = 1
        while (RetryPolicy.shouldRetry(result) && RetryPolicy.hasNextAttempt(attempt)) {
            delay(RetryPolicy.delayMillis(attempt))
            attempt += 1
            result = service.checkin(site, browser)
        }
        return result
    }
}
