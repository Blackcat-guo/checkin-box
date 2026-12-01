package com.checkinbox.webview

import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import java.util.concurrent.Executor

/**
 * 给 WebView 套代理（androidx.webkit 的 ProxyController）。
 *
 * 约定（DESIGN §9）：
 * - 只在用户显式打开代理开关时设置；关闭时 clearProxyOverride 回到直连。
 * - 代理失败绝不静默直连：设置失败就把结果回给调用方，由 UI 提示。
 * - 设备/WebView 不支持 PROXY_OVERRIDE 时直接返回 false，不假装成功。
 */
object ProxyApplier {

    fun isSupported(): Boolean = WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)

    /** 允许用户只填 host:port；没写协议时按 http 处理。 */
    fun normalize(spec: String): String? {
        val raw = spec.trim()
        if (raw.isEmpty()) return null
        return when {
            raw.startsWith("http://", true) -> raw
            raw.startsWith("https://", true) -> raw
            raw.startsWith("socks", true) -> raw
            else -> "http://$raw"
        }
    }

    /**
     * @param onResult true = 已生效；false = 设备不支持或地址无效（此时不要声称代理已开）。
     */
    fun apply(
        enabled: Boolean,
        spec: String,
        onResult: (Boolean) -> Unit = {}
    ) {
        if (!isSupported()) {
            onResult(false)
            return
        }
        val controller = ProxyController.getInstance()
        val executor = Executor { it.run() }
        if (!enabled) {
            controller.clearProxyOverride(executor) { onResult(true) }
            return
        }
        val url = normalize(spec)
        if (url == null) {
            onResult(false)
            return
        }
        val config = ProxyConfig.Builder()
            .addProxyRule(url)
            .addDirect("localhost")
            .addDirect("127.0.0.1")
            .build()
        controller.setProxyOverride(config, executor) { onResult(true) }
    }
}
