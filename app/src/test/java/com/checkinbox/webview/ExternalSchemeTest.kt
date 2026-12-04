package com.checkinbox.webview

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 外跳判定（OAuth 授权页常跳到自定义 scheme）。
 * 这些断言直接对应 R7 施工单里「scheme 判断抽纯函数 + 单测」的要求。
 */
class ExternalSchemeTest {

    @Test
    fun httpAndHttps_stayInsideWebView() {
        assertFalse(ExternalScheme.isExternal("https://glados.cloud/console/checkin"))
        assertFalse(ExternalScheme.isExternal("http://minekuai.cn/membership"))
    }

    @Test
    fun schemeComparison_isCaseInsensitive() {
        assertFalse(ExternalScheme.isExternal("HTTPS://GLADOS.CLOUD/"))
        assertFalse(ExternalScheme.isExternal("Http://example.com"))
    }

    @Test
    fun oauthCallbackScheme_jumpsOut() {
        assertTrue(ExternalScheme.isExternal("oauth2://callback?code=abc"))
        assertTrue(ExternalScheme.isExternal("myapp://auth/cb"))
    }

    @Test
    fun androidIntentScheme_jumpsOut() {
        assertTrue(ExternalScheme.isExternal("intent://scan/#Intent;scheme=zxing;end"))
    }

    @Test
    fun systemSchemes_jumpOut() {
        assertTrue(ExternalScheme.isExternal("mailto:hi@example.com"))
        assertTrue(ExternalScheme.isExternal("tel:10086"))
    }

    @Test
    fun relativePath_hasNoScheme_staysInside() {
        assertFalse(ExternalScheme.isExternal("/login"))
        assertFalse(ExternalScheme.isExternal("login.html"))
        assertFalse(ExternalScheme.isExternal("?redirect=/console"))
    }

    @Test
    fun blankInput_isNotExternal() {
        assertFalse(ExternalScheme.isExternal(""))
        assertFalse(ExternalScheme.isExternal("   "))
        assertFalse(ExternalScheme.isExternal(null))
    }

    @Test
    fun malformedScheme_isNotExternal() {
        // 冒号在开头、或 scheme 以非字母开头：不是合法 scheme，交回 WebView 处理，避免瞎跳。
        assertFalse(ExternalScheme.isExternal(":/broken"))
        assertFalse(ExternalScheme.isExternal("1http://example.com"))
        assertFalse(ExternalScheme.isExternal("ht tp://example.com"))
    }

    @Test
    fun leadingAndTrailingSpaces_areTrimmed() {
        assertFalse(ExternalScheme.isExternal("  https://example.com  "))
        assertTrue(ExternalScheme.isExternal("  oauth2://cb  "))
    }
}