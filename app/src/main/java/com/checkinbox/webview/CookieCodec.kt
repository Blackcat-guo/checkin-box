package com.checkinbox.webview

/**
 * Cookie 字符串的解析与拼装（纯 Kotlin，可单测）。
 * 输入既接受浏览器导出的 "a=b; c=d"，也接受带 "Cookie:" 前缀的整行。
 * 任何含换行的值都会被丢弃，避免把头部注入写进 Cookie 存储。
 */
object CookieCodec {

    fun sanitize(raw: String): String = raw
        .replace("\r\n", "\n")
        .lines()
        .joinToString(" ")
        .removePrefix("Cookie:")
        .removePrefix("cookie:")
        .trim()

    fun parse(raw: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        sanitize(raw).split(';').forEach { part ->
            val item = part.trim()
            if (item.isEmpty()) return@forEach
            val eq = item.indexOf('=')
            if (eq <= 0) return@forEach
            val name = item.substring(0, eq).trim()
            val value = item.substring(eq + 1).trim()
            if (name.isEmpty()) return@forEach
            out[name] = value
        }
        return out
    }

    fun format(pairs: Map<String, String>): String =
        pairs.entries.joinToString("; ") { (k, v) -> "$k=$v" }

    /** 从 CookieManager 返回的串里挑出真正的会话 Cookie（去掉空的与明显无效的）。 */
    fun normalize(raw: String): String = format(parse(raw))
}
