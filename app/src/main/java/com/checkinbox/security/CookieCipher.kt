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
 * 表现是站点要求重新登录，而不是闪退。[persistent] 会告诉 UI 当前是不是这一档。
 *
 * R5e：create() 的主路径不再做任何慢活（Keystore 探测/生成都落在后台 warmUp），
 * 主线程只做"取已有 key / 缺失则回落内存 key"。
 * R5f：密钥不再固定在实例里——每次加解密都通过 [keySupplier] 取当前可用 key。
 * 后台 warmUp 删掉失效 alias 并重建后，进程里早已创建的 CookieCipher（含 BackupService
 * 持有的那一个）会自动换用新 key，不再一路报「Cookie 加密失败」到下次启动。
 */
class CookieCipher internal constructor(
    private val keySupplier: () -> SecretKey,
    /** 密钥是否持久（false = 内存密钥，重启后旧 Cookie 解不开）。 */
    val persistent: Boolean = true
) {
    /** 供纯 JVM 单测注入固定密钥；生产路径用 [create]。 */
    constructor(key: SecretKey, persistent: Boolean = true) : this({ key }, persistent)

    fun encrypt(cookie: String, siteId: Long): ByteArray =
        CryptoBox.encrypt(keySupplier(), cookie.toByteArray(Charsets.UTF_8), aad(siteId))

    fun decrypt(blob: ByteArray, siteId: Long): String =
        String(CryptoBox.decrypt(keySupplier(), blob, aad(siteId)), Charsets.UTF_8)

    private fun aad(siteId: Long): ByteArray = "site:$siteId".toByteArray(Charsets.UTF_8)

    companion object {
        /** 内存兜底密钥：整个进程固定一把，否则同一次运行里刚存的 Cookie 自己都解不开。 */
        private val MEMORY_KEY: SecretKey by lazy {
            SecretKeySpec(ByteArray(32).also { SecureRandom().nextBytes(it) }, "AES")
        }

        /**
         * 生产入口：永远不抛异常。Keystore 坏了也要让 App 起来，
         * 只是登录态需要用户重新登录一次。
         *
         * 慢活策略（R5e / ANR 修复）：第一步只用 allowSlowWork=false 取已有 key；
         * key 缺失/都不可用就回到内存密钥。真正的探测/生成全部走 [KeystoreKeys.warmUp] 后台线程。
         */
        fun create(): CookieCipher {
            val persistent = runCatching { KeystoreKeys.secretKey(KeystoreKeys.ALIAS_COOKIE, allowSlowWork = false) }
                .recoverCatching { KeystoreKeys.fallbackSecretKey(allowSlowWork = false) }
                .isSuccess

            if (!persistent) {
                // 内存密钥档：只留证，**不在这里补建**——补建是慢活，必须交给调用方（Application）丢后台线程。
                CrashLogger.event("keystore", "CookieCipher 回落内存密钥（主备均不可用/缺失），本次运行用临时密钥")
            }

            return CookieCipher(
                keySupplier = {
                    CookieKeyResolver.resolve(
                        { KeystoreKeys.secretKey(KeystoreKeys.ALIAS_COOKIE, allowSlowWork = false) },
                        { KeystoreKeys.fallbackSecretKey(allowSlowWork = false) },
                        MEMORY_KEY
                    )
                },
                persistent = persistent
            )
        }
    }
}

/**
 * 每次加解密都重新解析密钥：主线程只做"取已有 key"的快活，慢活永远不在这里。
 * 后台 warmUp 重建 alias 后，下一次调用自然拿到新 key。
 */
object CookieKeyResolver {
    fun resolve(primary: () -> SecretKey, fallback: () -> SecretKey, memory: SecretKey): SecretKey =
        runCatching { primary() }.recoverCatching { fallback() }.getOrElse { memory }
}
