package com.checkinbox.security

import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM 封装。密钥由调用方提供（生产走 Android Keystore，测试用内存密钥），
 * 因此这一层可以在纯 JVM 单测里验证。
 */
object CryptoBox {
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_SIZE = 12
    private const val TAG_BITS = 128

    /** 输出布局：[12 字节 IV][密文+tag]。 */
    fun encrypt(key: SecretKey, plain: ByteArray, aad: ByteArray? = null): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        aad?.let { cipher.updateAAD(it) }
        val body = cipher.doFinal(plain)
        // AndroidKeyStore 的 GCM 自行生成 IV，禁止调用方提供（否则抛
        // InvalidAlgorithmParameterException: Caller-provided IV not permitted），
        // 而普通 JCE 实现必须显式传入 IV。统一在初始化后从 cipher.iv 取，
        // 输出布局仍为 [12 字节 IV][密文+tag]，与解密端保持一致。
        return cipher.iv + body
    }

    fun decrypt(key: SecretKey, blob: ByteArray, aad: ByteArray? = null): ByteArray {
        require(blob.size > IV_SIZE) { "cipher blob too short" }
        val iv = blob.copyOfRange(0, IV_SIZE)
        val body = blob.copyOfRange(IV_SIZE, blob.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        aad?.let { cipher.updateAAD(it) }
        return cipher.doFinal(body)
    }
}
