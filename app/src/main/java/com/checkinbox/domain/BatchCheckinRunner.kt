package com.checkinbox.domain

import android.content.Context
import com.checkinbox.data.Site
import com.checkinbox.data.SiteDao
import com.checkinbox.engine.CheckinResult
import com.checkinbox.engine.RetryPolicy
import com.checkinbox.webview.BrowserController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 一个站点的批量执行结果。 */
data class BatchItem(val siteId: Long, val name: String, val status: String, val message: String)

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

        val browser = withContext(Dispatchers.Main) { BrowserController(context.applicationContext) }
        try {
            sites.forEachIndexed { index, site ->
                currentCoroutineContext().ensureActive()
                onProgress(BatchProgress(index, sites.size, site.name, items.toList()))
                val result = checkinWithRetry(site, browser)
                items += BatchItem(site.id, site.name, result.status, result.message)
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
