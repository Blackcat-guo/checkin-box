package com.checkinbox.security

import javax.crypto.SecretKey

/**
 * Cookie 字段级加密。AAD 绑定站点 id，避免把 A 站的密文挪到 B 站还能解开。
 */
class CookieCipher(private val key: SecretKey = KeystoreKeys.secretKey(KeystoreKeys.ALIAS_COOKIE)) {

    fun encrypt(cookie: String, siteId: Long): ByteArray =
        CryptoBox.encrypt(key, cookie.toByteArray(Charsets.UTF_8), aad(siteId))

    fun decrypt(blob: ByteArray, siteId: Long): String =
        String(CryptoBox.decrypt(key, blob, aad(siteId)), Charsets.UTF_8)

    private fun aad(siteId: Long): ByteArray = "site:$siteId".toByteArray(Charsets.UTF_8)
}
