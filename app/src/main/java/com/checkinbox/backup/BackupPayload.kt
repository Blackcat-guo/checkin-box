package com.checkinbox.backup

import com.checkinbox.data.Account
import com.checkinbox.data.LoginType
import com.checkinbox.data.Site
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 备份的明文结构（.cbox 里装的是它序列化后再加密的字节）。
 * Cookie 在这里是**明文**——所以整份 payload 必须先过 BackupCodec 才能落盘，
 * 绝不允许把 json 直接写到外部存储。
 */
@Serializable
data class BackupPayload(
    val schema: Int = SCHEMA,
    val exportedAt: Long = System.currentTimeMillis(),
    val appVersion: String = "",
    val sites: List<BackupSite> = emptyList(),
    val accounts: List<BackupAccount> = emptyList()
) {
    companion object {
        const val SCHEMA = 1
        private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

        fun encode(payload: BackupPayload): ByteArray =
            json.encodeToString(serializer(), payload).toByteArray(Charsets.UTF_8)

        fun decode(bytes: ByteArray): BackupPayload =
            json.decodeFromString(serializer(), String(bytes, Charsets.UTF_8))
    }
}

@Serializable
data class BackupSite(
    val id: Long,
    val name: String,
    val url: String,
    val iconUrl: String? = null,
    val groupName: String = "",
    val enabled: Boolean = true,
    val sortOrder: Int = 0,
    val intervalMinutes: Int = 1440,
    val ruleJson: String? = null,
    val createdAt: Long = 0,
    /** 0 跟随全局 / 1 总走代理 / 2 总直连；老备份没有这个字段，缺省 0。 */
    val proxyMode: Int = 0
) {
    /**
     * 落库前收敛代理模式：老备份（没有 proxyMode 字段）解出来就是缺省 0，
     * 手改过的脏值也一律回落 0（跟随全局），不让非法值写进 Room。
     */
    fun normalizedProxyMode(): Int = proxyMode.takeIf { it in 0..2 } ?: 0
}

/** 备份里的账号：cookie 是明文，只有整包加密后才安全。 */
@Serializable
data class BackupAccount(
    val siteId: Long,
    val label: String,
    val enabled: Boolean = true,
    val cookie: String? = null,
    val userAgent: String? = null,
    val lastCheckinAt: Long? = null,
    val streakDays: Int = 0,
    val totalCount: Int = 0,
    /** 登录方式 0 Cookie / 1 账号密码 / 2 OAuth；老备份没有这个字段，缺省 0。 */
    val loginType: Int = 0,
    /** 账号名（不是密码）。密码从不进备份。 */
    val loginName: String? = null,
    val oauthProvider: String? = null,
    val lastLoginAt: Long? = null
)

fun Site.toBackupSite(): BackupSite = BackupSite(
    id = id,
    name = name,
    url = url,
    iconUrl = iconUrl,
    groupName = groupName,
    enabled = enabled,
    sortOrder = sortOrder,
    intervalMinutes = intervalMinutes,
    ruleJson = ruleJson,
    createdAt = createdAt,
    proxyMode = proxyMode
)

fun Account.toBackupAccount(cookie: String?): BackupAccount = BackupAccount(
    siteId = siteId,
    label = label,
    enabled = enabled,
    cookie = cookie,
    userAgent = userAgent,
    lastCheckinAt = lastCheckinAt,
    streakDays = streakDays,
    totalCount = totalCount,
    loginType = LoginType.normalizedLoginType(loginType),
    loginName = loginName,
    oauthProvider = oauthProvider,
    lastLoginAt = lastLoginAt
)
