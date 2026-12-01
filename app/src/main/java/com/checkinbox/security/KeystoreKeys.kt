package com.checkinbox.security

import android.os.Build
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import com.checkinbox.diag.CrashLogger
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 在 Android Keystore 中取（或创建）用于 Cookie 的 AES-256 密钥。
 *
 * 防御要点（闪退排查结论）：
 * - StrongBox 只在设备真支持时用，不支持就落 TEE；两者都失败时由调用方回落内存密钥，
 *   绝不把异常抛到 Application.onCreate（那样是"一启动就闪退"）。
 * - 已存在的密钥可能已经永久失效（KeyPermanentlyInvalidatedException：系统升级、
 *   锁屏方式变更、恢复出厂后残留的 alias）。取到密钥先做一次可用性探测，不可用就删掉重建。
 * - **主线程不许等 Keystore**（R5e）：真机上生成 StrongBox 密钥曾把主线程卡住 19.4 秒，
 *   被系统当 ANR 杀掉，用户看到的就是"一操作就闪退"。所以主线程路径
 *   [secretKey] 先返回已有密钥、不探测、不生成，把慢活丢给后台线程（见 [warmUp]）；
 *   探测与生成必须显式传 [allowSlowWork] = true，且只在后台线程传。
 */
object KeystoreKeys {
    const val ALIAS_COOKIE = "checkinbox.cookie.v1"
    const val ALIAS_BACKUP = "checkinbox.backup.v1"

    /** 主密钥建不出来时的备用 alias（同一套参数，只是换名字重试一次）。 */
    private const val ALIAS_COOKIE_FALLBACK = "checkinbox.cookie.v1.fallback"

    private const val PROVIDER = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128

    /**
     * 取（或创建）密钥。失败会抛出异常，调用方必须自己兜住——
     * 生产路径请用 [CookieCipher.create] 而不是直接调这里。
     *
     * [allowSlowWork] = false（默认，主线程安全）：已有密钥直接返回、**不做探测、不生成**，
     * 快路径通常几十毫秒。为 true 时才会做 GCM 可用性探测、失效重建与密钥生成，只能后台线程用。
     */
    fun secretKey(alias: String, allowSlowWork: Boolean = false): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        val existing = store.getEntry(alias, null) as? KeyStore.SecretKeyEntry
        if (existing != null) {
            if (!allowSlowWork) return existing.secretKey
            if (isUsable(existing.secretKey)) return existing.secretKey
            // 失效的密钥永远解不开旧密文了，删掉重建是唯一出路（旧 Cookie 会变成"需重新登录"）。
            runCatching { store.deleteEntry(alias) }
            CrashLogger.event("keystore", "密钥 $alias 已永久失效，删除后重建")
        } else if (!allowSlowWork) {
            throw KeyMissingException(alias)
        }
        return generate(alias)
    }

    /** 备用 alias 取密钥，主 alias 建不出来时用。参数语义同 [secretKey]。 */
    fun fallbackSecretKey(allowSlowWork: Boolean = false): SecretKey =
        secretKey(ALIAS_COOKIE_FALLBACK, allowSlowWork)

    /** 密钥还不存在、而当前线程不允许生成时抛这个；调用方据此决定"先用临时密钥、后台补建"。 */
    class KeyMissingException(val alias: String) : Exception("密钥 $alias 尚未创建")

    /**
     * 后台预热：做一次完整的探测/重建/生成，让下一次启动的主线程快路径能直接命中。
     * 幂等，重复调用无害。**只能在后台线程调用**（会阻塞数秒）。
     */
    fun warmUp() {
        val started = SystemClock.elapsedRealtime()
        runCatching { secretKey(ALIAS_COOKIE, allowSlowWork = true) }
            .onSuccess {
                val cost = SystemClock.elapsedRealtime() - started
                if (cost > 300) CrashLogger.breadcrumb("Keystore 预热完成 耗时" + cost + "ms")
            }
            .onFailure {
                CrashLogger.event("keystore", "Keystore 预热失败（主密钥）", it)
                runCatching { secretKey(ALIAS_COOKIE_FALLBACK, allowSlowWork = true) }
                    .onFailure { fallback -> CrashLogger.event("keystore", "Keystore 预热失败（备用密钥）", fallback) }
            }
    }

    /** 真机探测：GCM 初始化能过，说明这把 key 还能用。会走 Keystore，只许后台线程调。 */
    fun isUsable(key: SecretKey): Boolean = try {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, ByteArray(12)))
        true
    } catch (_: KeyPermanentlyInvalidatedException) {
        false
    } catch (_: Exception) {
        // 少数机型在探测时抛 ProviderException，按不可用处理。
        false
    }

    private fun generate(alias: String): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                generator.init(spec(alias, strongBox = true))
                return generator.generateKey()
            } catch (_: Exception) {
                // 设备没有安全芯片 / 厂商实现拒绝：安静回落到 TEE。
            }
        }
        generator.init(spec(alias, strongBox = false))
        return generator.generateKey()
    }

    private fun spec(alias: String, strongBox: Boolean): KeyGenParameterSpec {
        val builder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
        if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            builder.setIsStrongBoxBacked(true)
        }
        return builder.build()
    }
}
