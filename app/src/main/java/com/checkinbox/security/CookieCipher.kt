package com.checkinbox.security

import com.checkinbox.diag.CrashLogger
import java.security.SecureRandom
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Cookie 字段级加密。AAD 绑定站点 id，避免把 A 站的密文挪到 B 站还能解开。
 *
 * 密钥来源按可靠性递减：主 alias → 备用 alias → 进程内随机密钥。
 * 最后一档只为"别让 App 起不来"：用它加密的 Cookie 下次启动就解不开了，
 * 表现是站点要求重新登录，而不是闪退。 [persistent] 会告诉 UI 当前是不是这一档。
 *
 * R5e：create() 的主路径不再做任何慢活（Keystore 探测/生成都落在后台 warmUp），
 * 主线程只做"取已有 key / 缺失则回落内存 key"。
 */
class CookieCipher(
    private val key: SecretKey,
    /** 密钥是否持久（false = 内存密钥，重启后旧 Cookie 解不开）。 */
    val persistent: Boolean = true
) {

    fun encrypt(cookie: String, siteId: Long): ByteArray =
        CryptoBox.encrypt(key, cookie.toByteArray(Charsets.UTF_8), aad(siteId))

    fun decrypt(blob: ByteArray, siteId: Long): String =
        String(CryptoBox.decrypt(key, blob, aad(siteId)), Charsets.UTF_8)

    private fun aad(siteId: Long): ByteArray = "site:$siteId".toByteArray(Charsets.UTF_8)

    companion object {
        /**
         * 生产入口：永远不抛异常。Keystore 坏了也要让 App 起来，
         * 只是登录态需要用户重新登录一次。
         *
         * 慢活策略（R5e / ANR 修复）：第一步只用 allowSlowWork=false 取已有 key；
         * key 缺失/都不可用就回到内存密钥。真正的探测/生成全部走 [KeystoreKeys.warmUp] 后台线程。
         */
        fun create(): CookieCipher {
            var cipher: CookieCipher? = null
            var slowNote: String? = null

            runCatching { cipher = CookieCipher(KeystoreKeys.secretKey(KeystoreKeys.ALIAS_COOKIE, allowSlowWork = false)) }
                .onFailure {
                    CrashLogger.event("keystore", "主密钥不可用，尝试备用 alias", it)
                    slowNote = "主密钥不可用"
                }

            if (cipher == null) {
                runCatching { cipher = CookieCipher(KeystoreKeys.fallbackSecretKey(allowSlowWork = false)) }
                    .onFailure { CrashLogger.event("keystore", "备用密钥也不可用，回落内存密钥", it) }
            }

            val resolved = cipher ?: CookieCipher(SecretKeySpec(ByteArray(32).also { SecureRandom().nextBytes(it) }, "AES"), persistent = false)
            if (!resolved.persistent) {
                // 内存密钥档：只留证，**不在这里补建**——补建是慢活，必须交给调用方（Application）丢后台线程。
                CrashLogger.event("keystore", "CookieCipher 回落内存密钥（主备均不可用/缺失），本次运行用临时密钥")
            }
            return resolved
        }
    }
}
