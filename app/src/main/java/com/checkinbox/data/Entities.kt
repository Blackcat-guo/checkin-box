package com.checkinbox.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** 一个站点。ruleJson 为 null 时走启发式签到。 */
@Entity(tableName = "sites")
data class Site(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val url: String,
    val iconUrl: String? = null,
    val groupName: String = "",
    val enabled: Boolean = true,
    val sortOrder: Int = 0,
    val intervalMinutes: Int = 1440,
    val lastRunAt: Long? = null,
    val lastStatus: String? = null,
    val ruleJson: String? = null,
    /**
     * 站点级代理模式：0 = 跟随全局设置，1 = 始终走代理，2 = 始终直连。
     * 取值见 [com.checkinbox.webview.ProxyRoute] 的 MODE_* 常量。
     * 注意 WebView 的 ProxyController 是进程级的（整个 App 只有一份配置），
     * 这个字段最终由 ProxyRoute.plan 汇总成一份全局配置，不是每站一个代理。
     */
    val proxyMode: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)

/** 站点下的一个登录账号。Cookie 只以密文形式落库。 */
@Entity(
    tableName = "accounts",
    foreignKeys = [ForeignKey(
        entity = Site::class,
        parentColumns = ["id"],
        childColumns = ["siteId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("siteId")]
)
data class Account(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val siteId: Long,
    val label: String,
    val enabled: Boolean = true,
    val cookieCipher: ByteArray? = null,
    val userAgent: String? = null,
    val lastCheckinAt: Long? = null,
    val streakDays: Int = 0,
    val totalCount: Int = 0,
    val lastError: String? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Account) return false
        return id == other.id && siteId == other.siteId && label == other.label &&
            enabled == other.enabled && userAgent == other.userAgent &&
            lastCheckinAt == other.lastCheckinAt && streakDays == other.streakDays &&
            totalCount == other.totalCount && lastError == other.lastError
    }

    override fun hashCode(): Int = id.hashCode()
}

/** 一次签到结果。status 取值见 CheckinStatus。 */
@Entity(
    tableName = "checkin_logs",
    foreignKeys = [ForeignKey(
        entity = Site::class,
        parentColumns = ["id"],
        childColumns = ["siteId"],
        onDelete = ForeignKey.CASCADE
    )],
    indices = [Index("siteId"), Index("ts")]
)
data class CheckinLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val siteId: Long,
    val accountId: Long? = null,
    val ts: Long = System.currentTimeMillis(),
    val status: String,
    val message: String = "",
    val screenshotPath: String? = null
)

/** 键值设置表：代理、生物识别开关、首次启动标记等。 */
@Entity(tableName = "settings")
data class Setting(
    @PrimaryKey val key: String,
    val value: String
)

object CheckinStatus {
    const val SUCCESS = "SUCCESS"
    const val ALREADY = "ALREADY"
    const val FAILED = "FAILED"
    const val NEED_LOGIN = "NEED_LOGIN"
    const val SKIPPED = "SKIPPED"
    const val UNKNOWN = "UNKNOWN"
}
