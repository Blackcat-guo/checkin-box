package com.checkinbox.webview

/**
 * 判断一个 URL 是否该交给系统外跳（OAuth 授权页常见的 oauth2://、intent://、mailto: 等自定义 scheme）。
 *
 * 纯 Kotlin，无 Android 依赖，便于 JVM 单测（见 ExternalSchemeTest）。
 */
object ExternalScheme {

    /**
     * true = scheme 不是 http/https，应交给系统 ACTION_VIEW 外跳；
     * false = 该 URL 可以在 WebView 内继续加载（含相对路径、畸形 URL）。
     */
    fun isExternal(url: String?): Boolean {
        val raw = url?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val colon = raw.indexOf(':')
        // 没有 scheme 前缀（例如 "/login" 或 "login.html"）时交给 WebView 自己按相对路径处理。
        if (colon <= 0) return false
        val scheme = raw.substring(0, colon).lowercase()
        // RFC 3986：scheme = ALPHA *( ALPHA / DIGIT / "+" / "-" / "." )
        if (scheme.isEmpty() || !scheme[0].isLetter()) return false
        if (!scheme.all { it.isLetterOrDigit() || it == '+' || it == '-' || it == '.' }) return false
        return scheme != "http" && scheme != "https"
    }
}
