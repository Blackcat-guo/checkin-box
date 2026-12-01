package com.checkinbox.domain

import java.net.URLDecoder

/**
 * 深链 checkinbox://auth 的解析。纯 JVM 实现，方便单测（不走 android.net.Uri）。
 *
 * 语义：用户在系统 Firefox 里登录完，站点或用户通过这条链接回到 App；
 * App 据此打开对应站点的内置浏览器再补一次登录。系统浏览器的 Cookie 依然读不到，这是硬边界。
 */
object AuthDeepLink {

    const val SCHEME = "checkinbox"
    const val HOST = "auth"

    data class Request(val siteId: Long?, val siteUrl: String?)

    /** 解析失败（不是我们的链接、没有可用参数）返回 null。 */
    fun parse(raw: String?): Request? {
        if (raw.isNullOrBlank()) return null
        val schemeEnd = raw.indexOf("://")
        if (schemeEnd <= 0) return null
        if (!raw.substring(0, schemeEnd).equals(SCHEME, ignoreCase = true)) return null

        val rest = raw.substring(schemeEnd + 3)
        val hashCut = rest.indexOf('#').let { if (it >= 0) it else rest.length }
        val beforeHash = rest.substring(0, hashCut)
        val queryStart = beforeHash.indexOf('?')
        val hostPart = (if (queryStart >= 0) beforeHash.substring(0, queryStart) else beforeHash).trim('/')
        if (!hostPart.equals(HOST, ignoreCase = true)) return null

        val query = if (queryStart >= 0) beforeHash.substring(queryStart + 1) else ""
        val params = HashMap<String, String>()
        query.split('&').filter { it.isNotBlank() }.forEach { pair ->
            val eq = pair.indexOf('=')
            if (eq > 0) {
                val key = decode(pair.substring(0, eq))
                val value = decode(pair.substring(eq + 1))
                params[key] = value
            }
        }

        val siteId = params["site"]?.toLongOrNull()
        val siteUrl = params["url"]?.takeIf { it.isNotBlank() }
        if (siteId == null && siteUrl == null) return null
        return Request(siteId = siteId, siteUrl = siteUrl)
    }

    private fun decode(value: String): String =
        runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
