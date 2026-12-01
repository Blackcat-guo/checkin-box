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
         */
        fun create(): CookieCipher {
            runCatching { return CookieCipher(KeystoreKeys.secretKey(KeystoreKeys.ALIAS_COOKIE)) }
                .onFailure { CrashLogger.event("keystore", "主密钥不可用，尝试备用 alias", it) }

            runCatching { return CookieCipher(KeystoreKeys.fallbackSecretKey()) }
                .onFailure { CrashLogger.event("keystore", "备用密钥也不可用，回落内存密钥", it) }

            val ephemeral = SecretKeySpec(ByteArray(32).also { SecureRandom().nextBytes(it) }, "AES")
            return CookieCipher(ephemeral, persistent = false)
        }
    }
}
