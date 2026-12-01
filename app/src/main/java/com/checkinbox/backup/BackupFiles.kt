package com.checkinbox.backup

import android.content.Context
import android.net.Uri
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 备份文件的读写：只碰调用方给的 SAF Uri，不猜外部存储路径。 */
object BackupFiles {

    fun suggestedName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        return "checkinbox-$stamp.cbox"
    }

    fun write(context: Context, uri: Uri, bytes: ByteArray): Result<Unit> = runCatching {
        val stream = context.contentResolver.openOutputStream(uri, "wt")
            ?: error("无法写入所选文件")
        stream.use { it.write(bytes) }
    }

    fun read(context: Context, uri: Uri): Result<ByteArray> = runCatching {
        val stream = context.contentResolver.openInputStream(uri)
            ?: error("无法读取所选文件")
        stream.use { it.readBytes() }
    }
}
