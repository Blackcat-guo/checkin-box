package com.checkinbox.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class CryptoBoxTest {

    private fun key(): SecretKey {
        val generator = KeyGenerator.getInstance("AES")
        generator.init(256)
        return generator.generateKey()
    }

    @Test
    fun encrypt_then_decrypt_round_trip() {
        val key = key()
        val plain = "sid=abc; uid=42".toByteArray()
        val blob = CryptoBox.encrypt(key, plain, "site:1".toByteArray())
        assertArrayEquals(plain, CryptoBox.decrypt(key, blob, "site:1".toByteArray()))
    }

    @Test
    fun cipher_text_does_not_contain_plain_text() {
        val plain = "sessionid=very-secret".toByteArray()
        val blob = CryptoBox.encrypt(key(), plain)
        assertTrue(!String(blob, Charsets.ISO_8859_1).contains("very-secret"))
    }

    @Test(expected = Exception::class)
    fun wrong_aad_fails_authentication() {
        val key = key()
        val blob = CryptoBox.encrypt(key, "x".toByteArray(), "site:1".toByteArray())
        CryptoBox.decrypt(key, blob, "site:2".toByteArray())
    }

    @Test
    fun two_encryptions_differ_by_iv() {
        val key = key()
        val first = CryptoBox.encrypt(key, "same".toByteArray())
        val second = CryptoBox.encrypt(key, "same".toByteArray())
        assertNotEquals(first.toList(), second.toList())
    }

    @Test
    fun random_bytes_never_leak_length_zero() {
        val key = key()
        val blob = CryptoBox.encrypt(key, ByteArray(0))
        assertTrue(blob.size >= 12 + 16)
    }
}
