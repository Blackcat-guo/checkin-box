package com.checkinbox.webview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ProxyRoute 是纯 JVM 逻辑（不引用 Android 类），所以能在这里把「全局开关 × 站点模式 × 本机能力」
 * 的组合全部断言一遍。代理配置一旦算错，用户的签到请求要么被静默直连、要么整站不可用，
 * 因此这里对「失败必须显式」的要求写得比一般测试更死。
 */
class ProxyRouteTest {

    // ---------- 模式常量与脏数据 ----------

    @Test
    fun effectiveMode_keepsKnownModes() {
        assertEquals(ProxyRoute.MODE_FOLLOW_GLOBAL, ProxyRoute.effectiveMode(0))
        assertEquals(ProxyRoute.MODE_ALWAYS_PROXY, ProxyRoute.effectiveMode(1))
        assertEquals(ProxyRoute.MODE_ALWAYS_DIRECT, ProxyRoute.effectiveMode(2))
    }

    @Test
    fun effectiveMode_fallsBackToFollowGlobal() {
        // 数据库里可能有历史脏值（-1 / 99），一律当「跟随全局」，不能让一个坏值让整份配置失效。
        assertEquals(ProxyRoute.MODE_FOLLOW_GLOBAL, ProxyRoute.effectiveMode(-1))
        assertEquals(ProxyRoute.MODE_FOLLOW_GLOBAL, ProxyRoute.effectiveMode(99))
    }

    @Test
    fun modeLabel_isChinese() {
        assertEquals("跟随全局", ProxyRoute.modeLabel(ProxyRoute.MODE_FOLLOW_GLOBAL))
        assertEquals("始终走代理", ProxyRoute.modeLabel(ProxyRoute.MODE_ALWAYS_PROXY))
        assertEquals("始终直连", ProxyRoute.modeLabel(ProxyRoute.MODE_ALWAYS_DIRECT))
    }

    // ---------- normalizeSpec ----------

    @Test
    fun normalizeSpec_keepsExplicitScheme() {
        assertEquals("http://127.0.0.1:7890", ProxyRoute.normalizeSpec("http://127.0.0.1:7890"))
        assertEquals("https://proxy.example.com:8443", ProxyRoute.normalizeSpec("https://proxy.example.com:8443"))
        assertEquals("socks5://127.0.0.1:1080", ProxyRoute.normalizeSpec("socks5://127.0.0.1:1080"))
    }

    @Test
    fun normalizeSpec_addsHttpWhenMissing() {
        assertEquals("http://127.0.0.1:7890", ProxyRoute.normalizeSpec("127.0.0.1:7890"))
        assertEquals("http://proxy.example.com", ProxyRoute.normalizeSpec("  proxy.example.com  "))
    }

    @Test
    fun normalizeSpec_blankIsNull() {
        assertEquals(null, ProxyRoute.normalizeSpec(null))
        assertEquals(null, ProxyRoute.normalizeSpec(""))
        assertEquals(null, ProxyRoute.normalizeSpec("   "))
    }

    // ---------- resolve：单站展示 / 拦截判断 ----------

    @Test
    fun resolve_alwaysProxy_withoutSpecIsUnsupported() {
        // 核心要求：mode=1 但全局没填地址 → 明确失败，绝不静默直连。
        val route = ProxyRoute.resolve(ProxyRoute.MODE_ALWAYS_PROXY, globalEnabled = false, globalSpec = "")
        assertTrue(route is Route.Unsupported)
        assertTrue((route as Route.Unsupported).reason.contains("没有填写代理地址"))
    }

    @Test
    fun resolve_alwaysProxy_usesSpecEvenWhenGlobalOff() {
        assertEquals(
            Route.Proxy("http://127.0.0.1:7890"),
            ProxyRoute.resolve(ProxyRoute.MODE_ALWAYS_PROXY, globalEnabled = false, globalSpec = "127.0.0.1:7890")
        )
    }

    @Test
    fun resolve_alwaysDirect_isDirectEvenWhenGlobalOn() {
        assertEquals(
            Route.Direct,
            ProxyRoute.resolve(ProxyRoute.MODE_ALWAYS_DIRECT, globalEnabled = true, globalSpec = "127.0.0.1:7890")
        )
    }

    @Test
    fun resolve_followGlobal_followsSwitch() {
        assertEquals(
            Route.Direct,
            ProxyRoute.resolve(ProxyRoute.MODE_FOLLOW_GLOBAL, globalEnabled = false, globalSpec = "127.0.0.1:7890")
        )
        assertEquals(
            Route.Proxy("http://127.0.0.1:7890"),
            ProxyRoute.resolve(ProxyRoute.MODE_FOLLOW_GLOBAL, globalEnabled = true, globalSpec = "127.0.0.1:7890")
        )
    }

    @Test
    fun resolve_followGlobal_onWithoutSpecIsUnsupported() {
        val route = ProxyRoute.resolve(ProxyRoute.MODE_FOLLOW_GLOBAL, globalEnabled = true, globalSpec = "")
        assertTrue(route is Route.Unsupported)
    }

    @Test
    fun resolve_unsupportedWebView_neverPretendsDirect() {
        // 本机不支持代理时，需要代理的站点必须报 Unsupported；本来直连的站点不受影响。
        val proxied = ProxyRoute.resolve(
            ProxyRoute.MODE_ALWAYS_PROXY, globalEnabled = false, globalSpec = "127.0.0.1:7890", proxySupported = false
        )
        assertTrue(proxied is Route.Unsupported)
        assertTrue((proxied as Route.Unsupported).reason.contains("不支持代理"))

        assertEquals(
            Route.Direct,
            ProxyRoute.resolve(
                ProxyRoute.MODE_ALWAYS_DIRECT, globalEnabled = true, globalSpec = "127.0.0.1:7890", proxySupported = false
            )
        )
    }

    // ---------- plan：整份进程级配置的组合表 ----------

    @Test
    fun plan_globalOffAndNoAlwaysProxy_isDirect() {
        val plan = ProxyRoute.plan(
            sites = listOf(
                SiteProxyRule("minekuai.cn", ProxyRoute.MODE_ALWAYS_DIRECT),
                SiteProxyRule("example.com", ProxyRoute.MODE_FOLLOW_GLOBAL)
            ),
            globalEnabled = false,
            globalSpec = "",
            reverseBypassSupported = true
        )
        assertEquals(ProxyPlan.Direct, plan)
    }

    @Test
    fun plan_needsProxyWithoutSpec_isUnavailable() {
        val plan = ProxyRoute.plan(
            sites = listOf(SiteProxyRule("glados.cloud", ProxyRoute.MODE_ALWAYS_PROXY)),
            globalEnabled = false,
            globalSpec = "",
            reverseBypassSupported = true
        )
        assertTrue(plan is ProxyPlan.Unavailable)
        assertTrue((plan as ProxyPlan.Unavailable).reason.contains("没有填写代理地址"))
    }

    @Test
    fun plan_globalOffWithAlwaysProxy_usesReverseWhitelist() {
        val plan = ProxyRoute.plan(
            sites = listOf(
                SiteProxyRule("glados.cloud", ProxyRoute.MODE_ALWAYS_PROXY),
                SiteProxyRule("minekuai.cn", ProxyRoute.MODE_FOLLOW_GLOBAL)
            ),
            globalEnabled = false,
            globalSpec = "127.0.0.1:7890",
            reverseBypassSupported = true
        )
        assertEquals(
            ProxyPlan.Proxy(
                spec = "http://127.0.0.1:7890",
                bypassHosts = listOf("glados.cloud"),
                reverse = true
            ),
            plan
        )
    }

    @Test
    fun plan_globalOffWithoutReverse_degradedToBlacklist() {
        // 能力不足时只能退化成「全部走代理 + 直连站点绕过」，且必须带降级说明让 UI 如实展示。
        val plan = ProxyRoute.plan(
            sites = listOf(
                SiteProxyRule("glados.cloud", ProxyRoute.MODE_ALWAYS_PROXY),
                SiteProxyRule("minekuai.cn", ProxyRoute.MODE_ALWAYS_DIRECT)
            ),
            globalEnabled = false,
            globalSpec = "127.0.0.1:7890",
            reverseBypassSupported = false
        )
        assertTrue(plan is ProxyPlan.Proxy)
        val proxy = plan as ProxyPlan.Proxy
        assertEquals(false, proxy.reverse)
        assertEquals(listOf("minekuai.cn"), proxy.bypassHosts)
        assertTrue(proxy.degradedNote != null)
    }

    @Test
    fun plan_globalOn_bypassesAlwaysDirectSites() {
        val plan = ProxyRoute.plan(
            sites = listOf(
                SiteProxyRule("glados.cloud", ProxyRoute.MODE_FOLLOW_GLOBAL),
                SiteProxyRule("minekuai.cn", ProxyRoute.MODE_ALWAYS_DIRECT)
            ),
            globalEnabled = true,
            globalSpec = "127.0.0.1:7890",
            reverseBypassSupported = true
        )
        assertEquals(
            ProxyPlan.Proxy(
                spec = "http://127.0.0.1:7890",
                bypassHosts = listOf("minekuai.cn"),
                reverse = false
            ),
            plan
        )
    }

    @Test
    fun plan_globalOnWithoutSpec_isUnavailable() {
        val plan = ProxyRoute.plan(
            sites = listOf(SiteProxyRule("glados.cloud", ProxyRoute.MODE_FOLLOW_GLOBAL)),
            globalEnabled = true,
            globalSpec = "   ",
            reverseBypassSupported = true
        )
        assertTrue(plan is ProxyPlan.Unavailable)
    }

    @Test
    fun plan_normalizesHostsAndDropsDuplicates() {
        val plan = ProxyRoute.plan(
            sites = listOf(
                SiteProxyRule("  GLaDOS.cloud ", ProxyRoute.MODE_ALWAYS_PROXY),
                SiteProxyRule("glados.cloud", ProxyRoute.MODE_ALWAYS_PROXY),
                SiteProxyRule("", ProxyRoute.MODE_ALWAYS_PROXY)
            ),
            globalEnabled = false,
            globalSpec = "http://127.0.0.1:7890",
            reverseBypassSupported = true
        )
        assertTrue(plan is ProxyPlan.Proxy)
        assertEquals(listOf("glados.cloud"), (plan as ProxyPlan.Proxy).bypassHosts)
    }

    // ---------- hostOf / bypassRulesFor ----------

    @Test
    fun hostOf_extractsHost() {
        assertEquals("glados.cloud", ProxyRoute.hostOf("https://glados.cloud/console/checkin"))
        assertEquals("minekuai.cn", ProxyRoute.hostOf("https://minekuai.cn/membership#checkin"))
        assertEquals("example.com", ProxyRoute.hostOf("http://user@example.com:8080/path?q=1"))
        assertEquals("example.com", ProxyRoute.hostOf("example.com/path"))
        assertEquals("", ProxyRoute.hostOf("   "))
    }

    @Test
    fun bypassRulesFor_coversBareAndSubdomain() {
        assertEquals(listOf("glados.cloud", "*.glados.cloud"), ProxyRoute.bypassRulesFor("glados.cloud"))
        assertEquals(listOf("glados.cloud", "*.glados.cloud"), ProxyRoute.bypassRulesFor(" GLaDOS.cloud "))
        assertEquals(emptyList<String>(), ProxyRoute.bypassRulesFor(""))
    }
}
