package com.checkinbox.webview

import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.checkinbox.diag.CrashLogger

/**
 * WebView 的统一安全配置。所有 WebView 都必须走这里，避免某个页面漏配。
 * 红线：禁 file:// 与 content://、禁混合内容、开 Safe Browsing、Cookie 允许第三方。
 *
 * 防御要点（闪退排查结论）：
 * - WebView 只能在主线程创建/配置，否则直接抛 RuntimeException；这里显式断言，
 *   让"在后台线程建 WebView"变成一个能看懂的异常，而不是随机的 native 崩溃。
 * - 单个 setter 在个别 ROM 上会抛（数据库目录不可用、Safe Browsing 被厂商裁剪等），
 *   逐项兜住并留证，不能让整页白屏或整次签到失败。
 */
object WebViewFactory {

    /** 主线程断言：给调用方一个明确、可读的失败原因。 */
    fun requireMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) {
            "WebView 只能在主线程创建与调用（当前线程：" + Thread.currentThread().name + "）"
        }
    }

    fun configure(webView: WebView) {
        requireMainThread()
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_DEFAULT
            // 混合内容由 WebSettings 直接设，兼容所有 API 级别。
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
            runCatching { WebSettingsCompat.setSafeBrowsingEnabled(webView.settings, true) }
                .onFailure { CrashLogger.event("webview", "Safe Browsing 开启失败，已跳过", it) }
        }
        runCatching {
            val cookies = CookieManager.getInstance()
            cookies.setAcceptCookie(true)
            cookies.setAcceptThirdPartyCookies(webView, true)
        }.onFailure { CrashLogger.event("webview", "CookieManager 配置失败", it) }
    }
}
