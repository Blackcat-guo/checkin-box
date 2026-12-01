package com.checkinbox.backup

import com.checkinbox.data.Account
import com.checkinbox.data.AccountDao
import com.checkinbox.data.Site
import com.checkinbox.data.SiteDao
import com.checkinbox.security.CookieCipher
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 备份编排层的往返测试：只碰纯 JVM 能跑的部分（假 DAO + 内存密钥的 CookieCipher）。
 * 重点验证 .cbox 里 proxyMode 的导出/导入语义，以及老备份的兼容。
 */
class BackupServiceTest {

    private val password = "correct horse".toCharArray()

    private fun service(sites: List<Site>, accounts: List<Account> = emptyList()): Triple<BackupService, FakeSiteDao, FakeAccountDao> {
        val siteDao = FakeSiteDao(sites)
        val accountDao = FakeAccountDao(accounts)
        return Triple(BackupService(siteDao, accountDao, cipher()), siteDao, accountDao)
    }

    private fun cipher(): CookieCipher {
        val key = SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "AES")
        return CookieCipher(key)
    }

    @Test
    fun export_then_import_keeps_proxy_mode_for_all_three_modes() = runTest {
        val (source, _, _) = service(
            sites = listOf(
                Site(id = 1, name = "跟随全局", url = "https://follow.example", proxyMode = 0),
                Site(id = 2, name = "总代理", url = "https://proxy.example", proxyMode = 1),
                Site(id = 3, name = "总直连", url = "https://direct.example", proxyMode = 2)
            )
        )
        val blob = source.exportBlob(password, "0.1.0")

        val (target, siteDao, _) = service(sites = emptyList())
        val report = target.importBlob(blob, password)

        assertEquals(3, report.sitesAdded)
        assertEquals(0, report.sitesReused)
        assertEquals(listOf(0, 1, 2), siteDao.rows.sortedBy { it.id }.map { it.proxyMode })
    }

    @Test
    fun import_updates_proxy_mode_of_reused_site() = runTest {
        val (source, _, _) = service(
            sites = listOf(Site(id = 10, name = "站点", url = "https://same.example", proxyMode = 2))
        )
        val blob = source.exportBlob(password, "0.1.0")

        val (target, siteDao, _) = service(
            sites = listOf(Site(id = 1, name = "本机旧站", url = "https://same.example", proxyMode = 0))
        )
        val report = target.importBlob(blob, password)

        assertEquals(0, report.sitesAdded)
        assertEquals(1, report.sitesReused)
        assertEquals(1, siteDao.rows.size)
        assertEquals(2, siteDao.rows.single().proxyMode)
    }

    @Test
    fun legacy_blob_without_proxy_mode_imports_as_follow_global() = runTest {
        // 老 App 导出的载荷：站点里没有 proxyMode 这个 key。
        val legacyJson = """{"schema":1,"appVersion":"0.0.9","sites":[{"id":1,"name":"老站","url":"https://legacy.example"}],"accounts":[]}"""
        val legacyPayload = BackupPayload.decode(legacyJson.toByteArray(Charsets.UTF_8))
        // 再用当前编码器写一遍：proxyMode 取缺省 0 时不会落字段，等价于老格式。
        val legacyJsonBytes = BackupPayload.encode(legacyPayload)
        assertFalse(String(legacyJsonBytes, Charsets.UTF_8).contains("proxyMode"))
        val legacyBlob = BackupCodec.encode(legacyJsonBytes, password)

        val (target, siteDao, _) = service(
            sites = listOf(Site(id = 1, name = "本机已有", url = "https://legacy.example", proxyMode = 2))
        )
        val report = target.importBlob(legacyBlob, password)

        assertEquals(1, report.sitesReused)
        assertEquals(0, siteDao.rows.single().proxyMode)
    }

    @Test
    fun out_of_range_proxy_mode_is_normalized_to_follow_global() = runTest {
        val dirtyJson = """{"schema":1,"sites":[{"id":1,"name":"脏数据","url":"https://dirty.example","proxyMode":7}],"accounts":[]}"""
        val blob = BackupCodec.encode(BackupPayload.encode(BackupPayload.decode(dirtyJson.toByteArray(Charsets.UTF_8))), password)

        val (target, siteDao, _) = service(sites = emptyList())
        target.importBlob(blob, password)

        assertEquals(0, siteDao.rows.single().proxyMode)
    }

    @Test
    fun import_round_trips_account_cookie_with_proxy_mode_intact() = runTest {
        val (source, _, _) = service(
            sites = listOf(Site(id = 1, name = "站点", url = "https://account.example", proxyMode = 1)),
            accounts = listOf(Account(id = 1, siteId = 1, label = "主号", cookieCipher = cipher().encrypt("sid=xyz", 1)))
        )
        val blob = source.exportBlob(password, "0.1.0")

        val (target, siteDao, accountDao) = service(sites = emptyList())
        val report = target.importBlob(blob, password)

        assertEquals(1, report.sitesAdded)
        assertEquals(1, report.accountsAdded)
        val importedSiteId = siteDao.rows.single().id
        assertEquals(1, siteDao.rows.single().proxyMode)
        val imported = accountDao.rows.single()
        assertEquals(importedSiteId, imported.siteId)
        assertEquals("sid=xyz", cipher().decrypt(imported.cookieCipher!!, importedSiteId))
    }
}

private class FakeSiteDao(initial: List<Site>) : SiteDao {
    val rows = initial.toMutableList()
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1

    override fun observeAll(): Flow<List<Site>> = flowOf(rows.toList())
    override suspend fun byId(id: Long): Site? = rows.firstOrNull { it.id == id }
    override suspend fun all(): List<Site> = rows.toList()
    override suspend fun insert(site: Site): Long {
        val id = if (site.id > 0) site.id else nextId++
        rows += site.copy(id = id)
        return id
    }
    override suspend fun update(site: Site) {
        val index = rows.indexOfFirst { it.id == site.id }
        if (index >= 0) rows[index] = site else rows += site
    }
    override suspend fun delete(site: Site) {
        rows.removeAll { it.id == site.id }
    }
}

private class FakeAccountDao(initial: List<Account>) : AccountDao {
    val rows = initial.toMutableList()
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1

    override fun observeBySite(siteId: Long): Flow<List<Account>> = flowOf(rows.filter { it.siteId == siteId })
    override suspend fun bySite(siteId: Long): List<Account> = rows.filter { it.siteId == siteId }
    override suspend fun all(): List<Account> = rows.toList()
    override suspend fun insert(account: Account): Long {
        val id = if (account.id > 0) account.id else nextId++
        rows += account.copy(id = id)
        return id
    }
    override suspend fun update(account: Account) {
        val index = rows.indexOfFirst { it.id == account.id }
        if (index >= 0) rows[index] = account else rows += account
    }
    override suspend fun delete(account: Account) {
        rows.removeAll { it.id == account.id }
    }
}
