package com.checkinbox.webview

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri

/**
 * 用系统浏览器完成登录（DESIGN §11：登录适配 Firefox）。
 *
 * 优先跳系统 Firefox（满足"登录要适配 Firefox"），其次 Custom Tabs，最后普通 ACTION_VIEW。
 *
 * 硬边界：系统浏览器的 Cookie 我们读不到。所以这里只负责"把用户送过去"；
 * 用户回来时走 [callbackUrl] 深链（checkinbox://auth），App 再开内置浏览器补一次登录。
 */
object FirefoxLauncher {

    /** Firefox 系包的常见包名；有就优先跳它。 */
    private val FIREFOX_PACKAGES = listOf(
        "org.mozilla.firefox",
        "org.mozilla.firefox_beta",
        "org.mozilla.fenix",
        "org.mozilla.firefox.vpn"
    )

    /** 回跳地址：checkinbox://auth?site=<id>&url=<站点网址>。 */
    fun callbackUrl(siteId: Long, siteUrl: String): String =
        "checkinbox://auth?site=" + siteId + "&url=" + percentEncode(siteUrl)

    /**
     * 纯 JVM 的 query 值转义（UTF-8 百分号编码）。
     * 不用 android.net.Uri.encode：那样这个函数在 JVM 单测里会拿到 null。
     */
    fun percentEncode(value: String): String {
        val sb = StringBuilder()
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val ch = byte.toInt() and 0xFF
            val c = ch.toChar()
            if (c.isLetterOrDigit() && ch < 0x80 || c in "-_.~") {
                sb.append(c)
            } else {
                sb.append('%').append(HEX[ch shr 4]).append(HEX[ch and 0x0F])
            }
        }
        return sb.toString()
    }

    private const val HEX = "0123456789ABCDEF"

    fun openLogin(context: Context, url: String, siteId: Long? = null): Boolean {
        val uri = url.toUri()
        val firefox = FIREFOX_PACKAGES.firstOrNull { isInstalled(context, it) }
        return if (firefox != null) {
            openWithPackage(context, uri, firefox)
        } else {
            openCustomTab(context, uri)
        }
    }

    private fun openWithPackage(context: Context, uri: Uri, pkg: String): Boolean = runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, uri)
                .setPackage(pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    }.getOrElse { openCustomTab(context, uri) }

    private fun openCustomTab(context: Context, uri: Uri): Boolean = runCatching {
        CustomTabsIntent.Builder()
            .setShowTitle(true)
            .build()
            .launchUrl(context, uri)
        true
    }.getOrElse {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
    }

    private fun isInstalled(context: Context, pkg: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    }.getOrDefault(false)
}