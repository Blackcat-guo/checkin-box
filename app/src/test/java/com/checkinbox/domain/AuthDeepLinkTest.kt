package com.checkinbox.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthDeepLinkTest {

    @Test
    fun parses_site_id() {
        val request = AuthDeepLink.parse("checkinbox://auth?site=7")
        assertEquals(7L, request?.siteId)
        assertNull(request?.siteUrl)
    }

    @Test
    fun parses_encoded_url() {
        val request = AuthDeepLink.parse("checkinbox://auth?site=3&url=https%3A%2F%2Fminekuai.cn%2Fmembership%23checkin")
        assertEquals(3L, request?.siteId)
        assertEquals("https://minekuai.cn/membership#checkin", request?.siteUrl)
    }

    @Test
    fun accepts_url_only() {
        val request = AuthDeepLink.parse("checkinbox://auth?url=https%3A%2F%2Fglados.cloud%2F")
        assertNull(request?.siteId)
        assertEquals("https://glados.cloud/", request?.siteUrl)
    }

    @Test
    fun rejects_foreign_links() {
        assertNull(AuthDeepLink.parse("https://auth?site=1"))
        assertNull(AuthDeepLink.parse("checkinbox://other?site=1"))
        assertNull(AuthDeepLink.parse("checkinbox://auth"))
        assertNull(AuthDeepLink.parse(null))
        assertNull(AuthDeepLink.parse(""))
    }

    @Test
    fun callback_url_round_trips() {
        val url = "https://minekuai.cn/membership#checkin"
        val callback = com.checkinbox.webview.FirefoxLauncher.callbackUrl(9, url)
        val parsed = AuthDeepLink.parse(callback)
        assertEquals(9L, parsed?.siteId)
        assertEquals(url, parsed?.siteUrl)
    }
}
