package com.checkinbox.webview

/**
 * 站点级代理路由（纯 JVM：不引用任何 Android / WebView 类，可直接单测）。
 *
 * ## 为什么不是「每站一个代理」
 * androidx.webkit 的 ProxyController 是 **进程级** 的：整个 App 同一时刻只有一份 ProxyConfig，
 * 没有 per-WebView 的开关。所以「哪些站点走代理」只能翻译成「一份全局配置 + 一份域名名单」，
 * 由 [plan] 把全部站点的 proxyMode 汇总成这份配置。
 *
 * ## WebView 名单的两种形态（最容易误解的地方）
 * - 黑名单形态（reverse = false）：addProxyRule 的代理对全部请求生效，bypass 名单里的域名直连。
 * - 白名单形态（reverse = true，需要 WebViewFeature.PROXY_OVERRIDE_REVERSE_BYPASS）：
 *   只有 bypass 名单里的域名走代理，其余全部直连。
 * - addProxyRule 与 addDirect 不是「按域名分流」，而是降序 fallback 链（前者不可用才退到后者），
 *   所以不能用 addDirect 表达「某些站点直连」。
 *
 * ## 组合表（G = 全局代理开关，S = 全局代理地址，R = 本机支持 reverse bypass）
 * | G  | 有站点「始终走代理」 | S 有效 | R  | 结果 |
 * |----|----------------------|--------|----|------|
 * | 关 | 否                   | -      | -  | [ProxyPlan.Direct]：clearProxyOverride，全部直连 |
 * | 关 | 是                   | 否     | -  | [ProxyPlan.Unavailable]：明确失败，不静默直连 |
 * | 关 | 是                   | 是     | 是 | reverse=true，bypass = 「始终走代理」站点域名，其余直连 |
 * | 关 | 是                   | 是     | 否 | reverse=false 降级，bypass = 「始终直连」站点域名，其余全走代理 |
 * | 开 | -                    | 否     | -  | [ProxyPlan.Unavailable]：明确失败 |
 * | 开 | -                    | 是     | -  | reverse=false，bypass = 「始终直连」站点域名，其余走代理 |
 *
 * 「跟随全局」的站点：G 开走代理、G 关直连；「始终直连」的站点永远落在 bypass 名单里。
 * 代理认证（user:pass）不支持：WebView 没有代理认证回调，URL 里的凭据会被忽略。
 */
object ProxyRoute {

    /** 跟随全局设置（默认）。 */
    const val MODE_FOLLOW_GLOBAL = 0
    /** 始终走代理：即使全局开关是关的，这个站点也走代理。 */
    const val MODE_ALWAYS_PROXY = 1
    /** 始终直连：即使全局开关是开的，这个站点也直连。 */
    const val MODE_ALWAYS_DIRECT = 2

    /** 数据库里可能有脏值，除 1/2 之外一律按「跟随全局」处理，避免一个坏值让整份配置失效。 */
    fun effectiveMode(mode: Int): Int = when (mode) {
        MODE_ALWAYS_PROXY -> MODE_ALWAYS_PROXY
        MODE_ALWAYS_DIRECT -> MODE_ALWAYS_DIRECT
        else -> MODE_FOLLOW_GLOBAL
    }

    fun modeLabel(mode: Int): String = when (effectiveMode(mode)) {
        MODE_ALWAYS_PROXY -> "始终走代理"
        MODE_ALWAYS_DIRECT -> "始终直连"
        else -> "跟随全局"
    }

    fun modeHint(mode: Int): String = when (effectiveMode(mode)) {
        MODE_ALWAYS_PROXY -> "不管全局开关，这个站点的页面都走代理（适合 glados.cloud 这类代理服务商自己的控制台）"
        MODE_ALWAYS_DIRECT -> "不管全局开关，这个站点的页面都直连（适合 minekuai.cn 这类国内更快、或本来不需要代理的站点）"
        else -> "全局代理开就走代理，关就直连"
    }

    /** 允许用户只填 host:port；没写协议时按 http 处理。空串 → null（= 没有可用地址）。 */
    fun normalizeSpec(spec: String?): String? {
        val raw = spec?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return when {
            raw.startsWith("http://", true) -> raw
            raw.startsWith("https://", true) -> raw
            raw.startsWith("socks", true) -> raw
            else -> "http://" + raw
        }
    }

    /**
     * 单个站点「本应」怎么走：给界面展示，也用于批量执行前的拦截判断。
     * proxySupported = false（本机 WebView 不支持 ProxyController）时，需要代理的站点一律给 Unsupported，
     * 绝不假装成 Direct。
     */
    fun resolve(
        mode: Int,
        globalEnabled: Boolean,
        globalSpec: String?,
        proxySupported: Boolean = true
    ): Route {
        val spec = normalizeSpec(globalSpec)
        val intended: Route = when (effectiveMode(mode)) {
            MODE_ALWAYS_PROXY -> if (spec == null) {
                Route.Unsupported("该站点设为「始终走代理」，但没有填写代理地址")
            } else {
                Route.Proxy(spec)
            }
            MODE_ALWAYS_DIRECT -> Route.Direct
            else -> when {
                !globalEnabled -> Route.Direct
                spec == null -> Route.Unsupported("全局代理已开启，但没有填写代理地址")
                else -> Route.Proxy(spec)
            }
        }
        return if (intended is Route.Proxy && !proxySupported) {
            Route.Unsupported("本机 WebView 不支持代理（ProxyController 不可用），无法让站点走代理")
        } else {
            intended
        }
    }

    /**
     * 把全部站点的 proxyMode + 全局设置汇总成一份进程级代理计划。
     * 组合表见类注释；纯函数，无副作用。
     */
    fun plan(
        sites: List<SiteProxyRule>,
        globalEnabled: Boolean,
        globalSpec: String?,
        reverseBypassSupported: Boolean
    ): ProxyPlan {
        val normalized = sites.map { SiteProxyRule(it.host.trim().lowercase(), effectiveMode(it.mode)) }
        val proxyHosts = hostsOf(normalized, MODE_ALWAYS_PROXY)
        val directHosts = hostsOf(normalized, MODE_ALWAYS_DIRECT)
        val spec = normalizeSpec(globalSpec)

        // 全局关、也没有站点要求走代理：整份计划就是直连，代理地址填没填都不影响。
        if (!globalEnabled && proxyHosts.isEmpty()) return ProxyPlan.Direct

        if (spec == null) {
            // 明确失败：不能因为缺地址就退成直连，否则「始终走代理」的站点会被静默直连。
            return ProxyPlan.Unavailable(
                if (!globalEnabled) {
                    "有站点设为「始终走代理」，但没有填写代理地址；为避免直连，代理设置没有生效"
                } else {
                    "代理已开启，但没有填写代理地址"
                }
            )
        }

        if (!globalEnabled) {
            // 只有部分站点需要代理：白名单形态最贴语义（只有这些域名走代理，其余直连）。
            return if (reverseBypassSupported) {
                ProxyPlan.Proxy(spec = spec, bypassHosts = proxyHosts, reverse = true)
            } else {
                ProxyPlan.Proxy(
                    spec = spec,
                    bypassHosts = directHosts,
                    reverse = false,
                    degradedNote = "本机 WebView 不支持按域名白名单，已退化为「全部走代理 + 直连站点绕过」"
                )
            }
        }

        // 全局开：黑名单形态，只有「始终直连」的站点绕过代理。
        return ProxyPlan.Proxy(spec = spec, bypassHosts = directHosts, reverse = false)
    }

    /** 从站点 URL 里取主机名；取不到就返回空串（调用方会跳过）。 */
    fun hostOf(url: String): String {
        val raw = url.trim()
        if (raw.isEmpty()) return ""
        val withScheme = when {
            raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
            else -> "https://" + raw
        }
        val host = runCatching { java.net.URI(withScheme).host.orEmpty() }.getOrDefault("")
        if (host.isNotBlank()) return host.lowercase()
        // URI 解析失败（例如带空格）时的兜底：手动剥掉 scheme 与路径。
        return raw
            .substringAfter("://", raw)
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore(':')
            .lowercase()
    }

    /** 主机名 → WebView bypass 规则（同时带裸域名与子域通配符）。 */
    fun bypassRulesFor(host: String): List<String> {
        val h = host.trim().lowercase()
        if (h.isEmpty()) return emptyList()
        return listOf(h, "*." + h)
    }

    private fun hostsOf(sites: List<SiteProxyRule>, mode: Int): List<String> =
        sites.filter { it.mode == mode }
            .map { it.host }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
}

/** 算代理计划需要的最小站点信息：域名 + 该站点的 proxyMode。 */
data class SiteProxyRule(val host: String, val mode: Int)

/** 单个站点的理论走向（不是实际生效的配置，实际生效的是 [ProxyPlan]）。 */
sealed interface Route {
    /** 直连。 */
    data object Direct : Route
    /** 走指定代理地址。 */
    data class Proxy(val spec: String) : Route
    /** 做不到，必须如实告知调用方（不允许静默直连）。 */
    data class Unsupported(val reason: String) : Route
}

/** 整个进程要应用的那一份 WebView 代理配置。 */
sealed interface ProxyPlan {
    /** 直连：clearProxyOverride。 */
    data object Direct : ProxyPlan
    /**
     * @param spec   规范化后的代理地址（http:// 或 https://）
     * @param bypassHosts 域名名单（不含通配符前缀，由调用方展开成 bypass 规则）
     * @param reverse true = 只有名单内走代理（白名单）；false = 名单内直连（黑名单）
     * @param degradedNote 非空表示本机能力不足、已降级，UI 要如实展示
     */
    data class Proxy(
        val spec: String,
        val bypassHosts: List<String>,
        val reverse: Boolean,
        val degradedNote: String? = null
    ) : ProxyPlan
    /** 配置不可用：调用方必须提示，不能当直连处理。 */
    data class Unavailable(val reason: String) : ProxyPlan
}
