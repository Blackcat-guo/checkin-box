package com.checkinbox.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodecTest {

    @Test
    fun encode_then_decode_round_trip() {
        val payload = """{"sites":[{"name":"GLaDOS"}]}""".toByteArray()
        val blob = BackupCodec.encode(payload, "correct horse".toCharArray())
        assertArrayEquals(payload, BackupCodec.decode(blob, "correct horse".toCharArray()))
    }

    @Test
    fun wrong_password_cannot_decrypt() {
        val blob = BackupCodec.encode("secret".toByteArray(), "right".toCharArray())
        var failed = false
        try {
            BackupCodec.decode(blob, "wrong".toCharArray())
        } catch (_: Exception) {
            failed = true
        }
        assertTrue(failed)
    }

    @Test
    fun header_is_magic_and_version() {
        val blob = BackupCodec.encode("x".toByteArray(), "p".toCharArray())
        assertTrue(String(blob.copyOfRange(0, 4), Charsets.US_ASCII) == "CBOX")
        assertTrue(blob[4] == 1.toByte())
    }

    @Test
    fun rejects_non_cbox_file() {
        var failed = false
        try {
            BackupCodec.decode(ByteArray(64), "p".toCharArray())
        } catch (_: Exception) {
            failed = true
        }
        assertTrue(failed)
    }
}
