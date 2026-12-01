package com.checkinbox.backup

import com.checkinbox.data.Account
import com.checkinbox.data.AccountDao
import com.checkinbox.data.Site
import com.checkinbox.data.SiteDao
import com.checkinbox.security.CookieCipher

/**
 * 备份的编排层：把数据库读成 [BackupPayload]、用 [BackupCodec] 加密成 .cbox；
 * 导入时按「站点网址 + 账号名」合并，避免重复建站。
 *
 * 安全约定：导出的 blob 里 Cookie 是明文，但整包已被口令加密；
 * 口令由 UI 传入并在调用后由调用方清零，这里不保存。
 */
class BackupService(
    private val siteDao: SiteDao,
    private val accountDao: AccountDao,
    private val cookieCipher: CookieCipher
) {

    /** 全量导出：所有站点 + 所有账号（含可解密出来的 Cookie 明文，随后立即整包加密）。 */
    suspend fun exportBlob(password: CharArray, appVersion: String): ByteArray {
        val sites = siteDao.all()
        val accounts = accountDao.all()
        return buildBlob(sites, accounts, password, appVersion)
    }

    /** 单站导出：只带这个站点和它的账号，用来在设备之间搬登录态。 */
    suspend fun exportSite(site: Site, password: CharArray, appVersion: String): ByteArray =
        buildBlob(listOf(site), accountDao.bySite(site.id), password, appVersion)

    private fun buildBlob(
        sites: List<Site>,
        accounts: List<Account>,
        password: CharArray,
        appVersion: String
    ): ByteArray {
        val payload = BackupPayload(
            appVersion = appVersion,
            sites = sites.map { it.toBackupSite() },
            accounts = accounts.map { account ->
                val plain = account.cookieCipher?.let { blob ->
                    runCatching { cookieCipher.decrypt(blob, account.siteId) }.getOrNull()
                }
                account.toBackupAccount(plain)
            }
        )
        return BackupCodec.encode(BackupPayload.encode(payload), password)
    }

    /**
     * 导入：解密 → 逐站点按 url 匹配（已有则复用 id，没有则新建）→ 逐账号按 label 合并。
     * 抛 IllegalArgumentException 表示文件或口令有问题，UI 直接展示 message。
     */
    suspend fun importBlob(blob: ByteArray, password: CharArray): ImportReport {
        val bytes = BackupCodec.decode(blob, password)
        val payload = BackupPayload.decode(bytes)
        require(payload.schema <= BackupPayload.SCHEMA) {
            "备份来自更新的版本（schema ${payload.schema}），请先升级 App"
        }

        val existingSites = siteDao.all()
        val idMap = HashMap<Long, Long>()
        var sitesAdded = 0
        var sitesReused = 0

        payload.sites.forEach { incoming ->
            val hit = existingSites.firstOrNull {
                it.url.trim().equals(incoming.url.trim(), ignoreCase = true)
            }
            if (hit != null) {
                idMap[incoming.id] = hit.id
                sitesReused++
            } else {
                val newId = siteDao.insert(
                    Site(
                        name = incoming.name,
                        url = incoming.url,
                        iconUrl = incoming.iconUrl,
                        groupName = incoming.groupName,
                        enabled = incoming.enabled,
                        sortOrder = incoming.sortOrder,
                        intervalMinutes = incoming.intervalMinutes,
                        ruleJson = incoming.ruleJson,
                        createdAt = if (incoming.createdAt > 0) incoming.createdAt else System.currentTimeMillis()
                    )
                )
                idMap[incoming.id] = newId
                sitesAdded++
            }
        }

        var accountsAdded = 0
        var accountsUpdated = 0

        payload.accounts.forEach { incoming ->
            val targetSiteId = idMap[incoming.siteId] ?: return@forEach
            val cipher = incoming.cookie
                ?.takeIf { it.isNotBlank() }
                ?.let { cookieCipher.encrypt(it, targetSiteId) }
            val current = accountDao.bySite(targetSiteId).firstOrNull { it.label == incoming.label }
            if (current == null) {
                accountDao.insert(
                    Account(
                        siteId = targetSiteId,
                        label = incoming.label,
                        enabled = incoming.enabled,
                        cookieCipher = cipher,
                        userAgent = incoming.userAgent,
                        lastCheckinAt = incoming.lastCheckinAt,
                        streakDays = incoming.streakDays,
                        totalCount = incoming.totalCount
                    )
                )
                accountsAdded++
            } else {
                accountDao.update(
                    current.copy(
                        enabled = incoming.enabled,
                        cookieCipher = cipher ?: current.cookieCipher,
                        userAgent = incoming.userAgent ?: current.userAgent,
                        lastCheckinAt = incoming.lastCheckinAt ?: current.lastCheckinAt,
                        streakDays = maxOf(current.streakDays, incoming.streakDays),
                        totalCount = maxOf(current.totalCount, incoming.totalCount)
                    )
                )
                accountsUpdated++
            }
        }

        return ImportReport(
            sitesAdded = sitesAdded,
            sitesReused = sitesReused,
            accountsAdded = accountsAdded,
            accountsUpdated = accountsUpdated
        )
    }
}

/** 一次导入的结果，UI 用它拼一句人话反馈。 */
data class ImportReport(
    val sitesAdded: Int,
    val sitesReused: Int,
    val accountsAdded: Int,
    val accountsUpdated: Int
) {
    fun summary(): String = buildString {
        append("站点新增 ").append(sitesAdded).append("、复用 ").append(sitesReused)
        append("；账号新增 ").append(accountsAdded).append("、更新 ").append(accountsUpdated)
    }
}
