package com.checkinbox.domain

import com.checkinbox.data.Account
import com.checkinbox.data.AccountDao
import com.checkinbox.data.LoginType
import com.checkinbox.data.Site
import com.checkinbox.security.CookieCipher
import com.checkinbox.webview.CookieCodec

/**
 * 三种登录方式的统一出口：Cookie 粘贴、账号密码填表、第三方跳转——终点都一样，
 * 拿到一份可用 Cookie，在这里加密落库。密码与第三方凭据永不进入数据库。
 *
 * R6：把原来 SiteDetailScreen 里的私有 saveCookie 提出来，加上登录方式/账号名/第三方来源/登录时间，
 * 让 UI 只需选择登录方式，落库规则集中在一处（也便于纯 JVM 单测）。
 */
object LoginSaver {
    const val DEFAULT_LABEL = "默认账号"

    /** 账号名派生出的标签最多取这么长，避免账号区一行被撑爆。 */
    private const val LOGIN_NAME_MAX = 24

    /**
     * 账号标签：优先用用户填的；没填就用账号名截断；都没有则"默认账号"。
     * 保证同一站点下"同一账号名 → 同一个标签"，重复登录会更新而不是堆出一排重复账号。
     */
    fun derivedLabel(loginName: String?, label: String = ""): String {
        val given = label.trim()
        if (given.isNotEmpty()) return given
        val name = loginName?.trim().orEmpty()
        return if (name.isEmpty()) DEFAULT_LABEL else name.take(LOGIN_NAME_MAX)
    }

    /**
     * 保存一次登录结果。
     *
     * @return 落库后的账号；Cookie 为空（没登录成功/没抓到）时返回 null，且不写库。
     * @throws CookieSaveException 加密失败（Keystore 失效等），文案可直接展示给用户。
     */
    suspend fun save(
        accountDao: AccountDao,
        cookieCipher: CookieCipher,
        site: Site,
        cookie: String,
        loginType: Int = LoginType.COOKIE,
        loginName: String? = null,
        oauthProvider: String? = null,
        label: String = "",
        now: Long = System.currentTimeMillis()
    ): Account? {
        val normalized = CookieCodec.normalize(cookie)
        if (normalized.isBlank()) return null

        val resolvedLabel = derivedLabel(loginName, label)
        val type = LoginType.normalizedLoginType(loginType)
        val name = loginName?.trim()?.takeIf { it.isNotEmpty() }
        val provider = oauthProvider?.trim()?.takeIf { it.isNotEmpty() }

        // encrypt 是全仓库唯一可能抛 Keystore 异常（key 失效、AEAD 校验失败）的地方；
        // 统一转成带中文文案的 CookieSaveException，调用方只需展示消息。
        val cipher = try {
            cookieCipher.encrypt(normalized, site.id)
        } catch (error: Throwable) {
            throw CookieSaveException("Cookie 加密失败（系统密钥可能已失效），请重新登录后再试", error)
        }

        val existing = accountDao.bySite(site.id).firstOrNull { it.label == resolvedLabel }
        return if (existing == null) {
            val created = Account(
                siteId = site.id,
                label = resolvedLabel,
                cookieCipher = cipher,
                loginType = type,
                loginName = name,
                oauthProvider = provider,
                lastLoginAt = now
            )
            created.copy(id = accountDao.insert(created))
        } else {
            val updated = existing.copy(
                cookieCipher = cipher,
                loginType = type,
                loginName = name,
                oauthProvider = provider,
                lastLoginAt = now
            )
            accountDao.update(updated)
            updated
        }
    }
}

/** 保存 Cookie 失败：消息是给用户看的中文，调用方直接展示。 */
class CookieSaveException(message: String, cause: Throwable? = null) : Exception(message, cause)
