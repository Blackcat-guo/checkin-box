package com.checkinbox.backup

import com.checkinbox.security.CryptoBox
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 备份文件格式（.cbox）：
 *   magic "CBOX" (4) | version (1) | salt (16) | iv (12) | ciphertext+tag
 * 密钥由口令经 PBKDF2-HMAC-SHA256（210000 次）派生，口令绝不落盘。
 */
object BackupCodec {
    private val MAGIC = byteArrayOf(0x43, 0x42, 0x4F, 0x58) // CBOX
    private const val VERSION: Byte = 1
    private const val SALT_SIZE = 16
    private const val ITERATIONS = 210_000
    private const val KEY_BITS = 256
    private const val IV_SIZE = 12
    private const val TAG_BITS = 128

    fun encode(payload: ByteArray, password: CharArray): ByteArray {
        val salt = ByteArray(SALT_SIZE).also { SecureRandom().nextBytes(it) }
        val key = deriveKey(password, salt)
        val iv = ByteArray(IV_SIZE).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        val body = cipher.doFinal(payload)
        return MAGIC + byteArrayOf(VERSION) + salt + iv + body
    }

    fun decode(blob: ByteArray, password: CharArray): ByteArray {
        require(blob.size > MAGIC.size + 1 + SALT_SIZE + IV_SIZE) { "backup blob too short" }
        require(blob.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) { "not a .cbox file" }
        val version = blob[MAGIC.size]
        require(version == VERSION) { "unsupported .cbox version: $version" }
        var offset = MAGIC.size + 1
        val salt = blob.copyOfRange(offset, offset + SALT_SIZE); offset += SALT_SIZE
        val iv = blob.copyOfRange(offset, offset + IV_SIZE); offset += IV_SIZE
        val body = blob.copyOfRange(offset, blob.size)
        val key = deriveKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(body)
    }

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(password, salt, ITERATIONS, KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
