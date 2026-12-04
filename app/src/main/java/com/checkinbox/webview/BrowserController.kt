package com.checkinbox.webview

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import com.checkinbox.diag.CrashLogger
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

    /** 应用级 Context：进程级代理计划要读数据库与全局设置，不能持有 Activity。 */
    private val appContext: Context = context.applicationContext

    val webView: WebView = WebView(context).also { WebViewFactory.configure(it) }

    private var pageDone: CompletableDeferred<Unit>? = null
    private var pickHandler: ((String, String) -> Unit)? = null

    /** OAuth 授权页跳第三方 scheme 时回调，UI 用来提示「已跳转外部应用，回来点完成」。 */
    var onExternalJump: (() -> Unit)? = null

    /** 渲染进程被系统杀掉后，这个 WebView 实例已经不可用，后续操作直接短路成失败。 */
    @Volatile
    private var rendererGone: Boolean = false

    init {
        webView.webChromeClient = WebChromeClient()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                pageDone?.complete(Unit)
            }

            // OAuth 登录经常跳到第三方授权页（非 http/https scheme，例如 oauth2:// 或自定义
            // scheme 回调）。系统 WebView 无法渲染这类 scheme，直接返回 true 表示我们接管，
            // 并把它交给系统 ACTION_VIEW 外跳，用户去系统浏览器/对应 App 完成授权后回来。
            override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                val url = request?.url?.toString() ?: return false
                return openExternallyIfNeeded(url)
            }

            // 老版本 WebView 走这里（请求没有 WebResourceRequest 对象时）。
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                val u = url ?: return false
                return openExternallyIfNeeded(u)
            }

            // 渲染进程被系统回收/崩溃时若返回 false，系统会把整个 App 进程一起杀掉，
            // 用户看到的就是「没有堆栈的闪退」。返回 true 表示我们接管：这个 WebView
            // 实例已经废了（后续 load/eval 会立刻失败），但 App 活着。
            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                rendererGone = true
                CrashLogger.event(
                    "webview",
                    "渲染进程被回收 didCrash=" + (detail?.didCrash() ?: false) +
                        " priority=" + (detail?.rendererPriorityAtExit() ?: 0)
                )
                pageDone?.complete(Unit)
                return true
            }
        }
    }

    /** 应用一次进程级代理计划（幂等）：站点级「走代理 / 直连」在加载页面前生效。 */
    suspend fun ensureProxyPlan(): Boolean = ProxyPlanGate.ensure(appContext).ok

    /**
     * 加载页面。
     *
     * 注意：ProxyController 是**进程级**的（整个 App 一份配置，没有 per-WebView 的 API），
     * 所以这里不是「给这个 WebView 单独设代理」，而是保证「全部站点汇总出的那一份计划」已经应用。
     * 计划没变时 applyPlan 不会重复下发，代价只是一次 Room 查询。
     * WebView 的代理生效是异步的（配置下发完成才有回调），因此必须在 loadUrl 之前等它完成。
     */
    suspend fun load(url: String, timeoutMs: Long = 25_000): Boolean {
        ensureProxyPlan()
        return withContext(Dispatchers.Main) {
            val done = CompletableDeferred<Unit>()
            pageDone = done
            webView.loadUrl(url)
            val ok = withTimeoutOrNull(timeoutMs) { done.await(); true } ?: false
            pageDone = null
            // 渲染进程被杀时 pageDone 也会被完成，但这不等于页面加载成功。
            ok && !rendererGone
        }
    }

    /**
     * 执行 JS 并取回结果。
     *
     * 加超时是因为 evaluateJavascript 的回调在渲染进程卡住/被杀时永远不会触发，
     * 调用方会一直挂着（用户看到「点下去没反应」）。超时返回空串，调用方按「没取到」处理。
     */
    suspend fun eval(script: String, timeoutMs: Long = 8_000L): String = withContext(Dispatchers.Main) {
        if (rendererGone) return@withContext ""
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                webView.evaluateJavascript(script) { value ->
                    // 超时后协程已被取消，此时再 resume 会抛 IllegalStateException。
                    if (cont.isActive) cont.resume(unquote(value ?: ""))
                }
            }
        } ?: run {
            CrashLogger.event("webview", "evaluateJavascript 超时（回调未触发）")
            ""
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

    /**
     * 判断 URL 是否是 OAuth 第三方授权页的自定义 scheme（非 http/https）。
     * 是则交给系统 ACTION_VIEW 外跳，用户去系统浏览器/对应 App 完成授权后回来；
     * 并通知 UI（onExternalJump）显示「已跳转外部应用，回来点完成」提示。
     * 返回 true 表示我们已接管该 URL（WebView 不再加载它）。
     */
    private fun openExternallyIfNeeded(url: String): Boolean {
        if (!ExternalScheme.isExternal(url)) return false
        val scheme = url.substringBefore(':').lowercase()
        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
        runCatching { appContext.startActivity(intent) }
            .onFailure { CrashLogger.event("webview", "外部 scheme 外跳失败 scheme=" + scheme, it) }
        onExternalJump?.invoke()
        return true
    }

    fun destroy() {
        pickHandler = null
        // WebView 必须在主线程销毁；调用方（例如批量执行）可能从 IO 线程调进来。
        val work: () -> Unit = {
            runCatching {
                webView.stopLoading()
                webView.loadUrl("about:blank")
                webView.destroy()
            }.onFailure { CrashLogger.event("webview", "WebView destroy 失败", it) }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) work()
        else Handler(Looper.getMainLooper()).post(work)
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
