package com.checkinbox.backup

import com.checkinbox.data.Account
import com.checkinbox.data.Site
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupPayloadTest {

    @Test
    fun payload_round_trip_keeps_sites_and_accounts() {
        val payload = BackupPayload(
            appVersion = "0.1.0",
            sites = listOf(
                BackupSite(id = 1, name = "GLaDOS", url = "https://glados.cloud/console/checkin", ruleJson = null),
                BackupSite(id = 2, name = "Minekuai", url = "https://minekuai.cn/membership#checkin", ruleJson = "{}")
            ),
            accounts = listOf(
                BackupAccount(siteId = 1, label = "主号", cookie = "a=b; c=d"),
                BackupAccount(siteId = 2, label = "小号", cookie = null)
            )
        )
        val decoded = BackupPayload.decode(BackupPayload.encode(payload))
        assertEquals(BackupPayload.SCHEMA, decoded.schema)
        assertEquals(2, decoded.sites.size)
        assertEquals("GLaDOS", decoded.sites[0].name)
        assertEquals("{}", decoded.sites[1].ruleJson)
        assertEquals(2, decoded.accounts.size)
        assertEquals("a=b; c=d", decoded.accounts[0].cookie)
        assertNull(decoded.accounts[1].cookie)
    }

    @Test
    fun unknown_fields_are_ignored_for_forward_compat() {
        val raw = """{"schema":1,"sites":[],"accounts":[],"futureField":123}""".toByteArray()
        val decoded = BackupPayload.decode(raw)
        assertEquals(BackupPayload.SCHEMA, decoded.schema)
        assertTrue(decoded.sites.isEmpty())
    }

    @Test
    fun site_mapping_drops_runtime_fields() {
        val site = Site(
            id = 7,
            name = "站点",
            url = "https://example.com",
            lastRunAt = 123L,
            lastStatus = "SUCCESS"
        )
        val backup = site.toBackupSite()
        assertEquals(7L, backup.id)
        assertEquals("https://example.com", backup.url)
    }

    @Test
    fun account_mapping_takes_plaintext_cookie() {
        val account = Account(id = 3, siteId = 7, label = "默认", streakDays = 5, totalCount = 12)
        val backup = account.toBackupAccount("sid=xyz")
        assertEquals(7L, backup.siteId)
        assertEquals("sid=xyz", backup.cookie)
        assertEquals(5, backup.streakDays)
        assertEquals(12, backup.totalCount)
    }

    @Test
    fun proxy_mode_survives_payload_round_trip_for_all_modes() {
        val payload = BackupPayload(
            sites = listOf(
                BackupSite(id = 1, name = "跟随全局", url = "https://a.example", proxyMode = 0),
                BackupSite(id = 2, name = "总代理", url = "https://b.example", proxyMode = 1),
                BackupSite(id = 3, name = "总直连", url = "https://c.example", proxyMode = 2)
            )
        )
        val decoded = BackupPayload.decode(BackupPayload.encode(payload))
        assertEquals(listOf(0, 1, 2), decoded.sites.map { it.proxyMode })
        assertEquals(listOf(0, 1, 2), decoded.sites.map { it.normalizedProxyMode() })
    }

    @Test
    fun legacy_payload_without_proxy_mode_defaults_to_follow_global() {
        // 老版本 App 导出的备份：站点里根本没有 proxyMode 这个 key。
        val raw = """{"schema":1,"sites":[{"id":9,"name":"老站","url":"https://legacy.example","ruleJson":null}],"accounts":[]}"""
            .toByteArray()
        val decoded = BackupPayload.decode(raw)
        assertEquals(1, decoded.sites.size)
        assertEquals(0, decoded.sites[0].proxyMode)
        assertEquals(0, decoded.sites[0].normalizedProxyMode())
    }

    @Test
    fun site_mapping_carries_proxy_mode() {
        val site = Site(id = 5, name = "站点", url = "https://example.com", proxyMode = 2)
        val backup = site.toBackupSite()
        assertEquals(2, backup.proxyMode)
        assertEquals(2, backup.normalizedProxyMode())
    }

    @Test
    fun out_of_range_proxy_mode_falls_back_to_follow_global() {
        val raw = """{"schema":1,"sites":[{"id":1,"name":"脏数据","url":"https://dirty.example","proxyMode":7}],"accounts":[]}"""
            .toByteArray()
        val decoded = BackupPayload.decode(raw)
        assertEquals(7, decoded.sites[0].proxyMode)
        assertEquals(0, decoded.sites[0].normalizedProxyMode())
    }

    @Test
    fun encrypted_blob_carries_the_payload() {
        val payload = BackupPayload(
            sites = listOf(BackupSite(id = 1, name = "S", url = "https://s.example"))
        )
        val blob = BackupCodec.encode(
            BackupPayload.encode(payload),
            "longpassword".toCharArray()
        )
        val decoded = BackupPayload.decode(
            BackupCodec.decode(blob, "longpassword".toCharArray())
        )
        assertEquals(1, decoded.sites.size)
        assertEquals("S", decoded.sites[0].name)
    }

    @Test
    fun login_fields_survive_payload_round_trip() {
        val payload = BackupPayload(
            accounts = listOf(
                BackupAccount(
                    siteId = 1,
                    label = "账号号",
                    cookie = "a=b",
                    loginType = com.checkinbox.data.LoginType.PASSWORD,
                    loginName = "tom",
                    oauthProvider = "github",
                    lastLoginAt = 1700000000000L
                )
            )
        )
        val decoded = BackupPayload.decode(BackupPayload.encode(payload))
        assertEquals(1, decoded.accounts.size)
        assertEquals(com.checkinbox.data.LoginType.PASSWORD, decoded.accounts[0].loginType)
        assertEquals("tom", decoded.accounts[0].loginName)
        assertEquals("github", decoded.accounts[0].oauthProvider)
        assertEquals(1700000000000L, decoded.accounts[0].lastLoginAt)
    }

    @Test
    fun legacy_payload_without_login_fields_defaults_to_cookie() {
        val raw = """{"schema":1,"sites":[],"accounts":[{"siteId":1,"label":"老账号","cookie":"a=b"}]}"""
            .toByteArray()
        val decoded = BackupPayload.decode(raw)
        assertEquals(1, decoded.accounts.size)
        assertEquals(0, decoded.accounts[0].loginType)
        assertNull(decoded.accounts[0].loginName)
        assertNull(decoded.accounts[0].oauthProvider)
        assertNull(decoded.accounts[0].lastLoginAt)
    }
}
