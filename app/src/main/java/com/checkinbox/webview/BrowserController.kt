package com.checkinbox.webview

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 一个站点的浏览器会话：持有 WebView，提供加载、取值、Cookie 读写。
 * 所有 WebView 调用都切到主线程，调用方（引擎）只写 suspend 代码。
 */
@SuppressLint("SetJavaScriptEnabled")
class BrowserController(context: Context) {

    val webView: WebView = WebView(context).also { WebViewFactory.configure(it) }

    private var pageDone: CompletableDeferred<Unit>? = null
    private var pickHandler: ((String, String) -> Unit)? = null

    init {
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                pageDone?.complete(Unit)
            }
        }
    }

    suspend fun load(url: String, timeoutMs: Long = 25_000): Boolean = withContext(Dispatchers.Main) {
        val done = CompletableDeferred<Unit>()
        pageDone = done
        webView.loadUrl(url)
        val ok = withTimeoutOrNull(timeoutMs) { done.await(); true } ?: false
        pageDone = null
        ok
    }

    suspend fun eval(script: String): String = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            webView.evaluateJavascript(script) { value -> cont.resume(unquote(value ?: "")) }
        }
    }

    /** 安装录制桥：页面里 window.CbBridge.onPick(selector, text) 会回调到这里。 */
    @SuppressLint("JavascriptInterface")
    fun installPicker(handler: (String, String) -> Unit) {
        pickHandler = handler
        webView.addJavascriptInterface(object {
            @JavascriptInterface
            fun onPick(selector: String, text: String) {
                pickHandler?.invoke(selector, text)
            }
        }, "CbBridge")
    }

    suspend fun startPicker() {
        eval(DomScriptBridge.PICKER)
    }

    fun currentUrl(): String? = webView.url

    fun cookiesFor(url: String): String? = CookieManager.getInstance().getCookie(url)

    /** 把导出的 Cookie 写回 WebView，后续请求就会带上登录态。 */
    suspend fun importCookies(url: String, cookie: String): Int = withContext(Dispatchers.Main) {
        val manager = CookieManager.getInstance()
        var count = 0
        CookieCodec.parse(cookie).forEach { (name, value) ->
            manager.setCookie(url, "$name=$value; path=/")
            count++
        }
        manager.flush()
        count
    }

    suspend fun flushCookies() = withContext(Dispatchers.Main) {
        CookieManager.getInstance().flush()
    }

    fun destroy() {
        pickHandler = null
        webView.stopLoading()
        webView.loadUrl("about:blank")
        webView.destroy()
    }

    private fun unquote(raw: String): String {
        if (raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            val body = raw.substring(1, raw.length - 1)
            return body.replace("\\n", "\n").replace("\\\"", "\"").replace("\\\\", "\\")
        }
        return if (raw == "null") "" else raw
    }
}

/** 只在这里引用 DomScript，避免 webview 包反向依赖 engine 的具体实现细节。 */
private object DomScriptBridge {
    val PICKER: String get() = com.checkinbox.engine.DomScript.PICKER
}
