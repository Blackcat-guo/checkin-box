package com.checkinbox.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertSame
import org.junit.Test
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * R5f：Keystore 后台预热换了 key 之后，进程里已有的 CookieCipher 必须跟着用新 key，
 * 否则用户会一直看到「Cookie 加密失败（系统密钥可能已失效）」。
 */
class CookieCipherTest {

    private fun key(seed: Int): SecretKey = SecretKeySpec(ByteArray(32) { (it + seed).toByte() }, "AES")

    @Test
    fun cipher_uses_refreshed_key_after_warmup() {
        var current: SecretKey = key(1)
        val cipher = CookieCipher({ current })
        val siteId = 7L

        current = key(2)
        val blob = cipher.encrypt("cookie=new", siteId)

        assertArrayEquals(
            "cookie=new".toByteArray(Charsets.UTF_8),
            CryptoBox.decrypt(key(2), blob, "site:$siteId".toByteArray(Charsets.UTF_8))
        )
    }

    @Test
    fun resolver_uses_fallback_when_primary_missing() {
        val fallback = key(3)
        val resolved = CookieKeyResolver.resolve({ throw NoSuchElementException("missing") }, { fallback }, key(9))
        assertSame(fallback, resolved)
    }

    @Test
    fun resolver_uses_memory_when_both_missing() {
        val memory = key(4)
        val resolved = CookieKeyResolver.resolve(
            { throw NoSuchElementException("primary") },
            { throw NoSuchElementException("fallback") },
            memory
        )
        assertSame(memory, resolved)
    }

}
