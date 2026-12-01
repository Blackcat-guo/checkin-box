package com.checkinbox.webview

import android.content.Context
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.checkinbox.CheckinBoxApp
import com.checkinbox.data.SettingsStore
import java.util.concurrent.Executor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 给 WebView 套代理（androidx.webkit 的 ProxyController）。
 *
 * 约定（DESIGN §9 / AGENTS §8）：
 * - 代理失败绝不静默直连：设置不成就把 false 回给调用方，由 UI 提示。
 * - 设备/WebView 不支持 PROXY_OVERRIDE 时直接返回 false，不假装成功。
 * - **ProxyController 是进程级的**：整个 App 同一时刻只有一份代理配置，没有 per-WebView 的 API。
 *   站点级开关只能汇总成一份计划（见 [ProxyRoute.plan]），由 [ProxyPlanGate] 统一应用。
 *
 * 关于「如实回报成功/失败」：androidx.webkit 1.12.1 的
 * setProxyOverride(config, executor, Runnable) / clearProxyOverride(executor, Runnable)
 * 只接受一个「已应用」回调，**没有错误回调**（该版本没有 ProxyOverrideCallback 之类的 API）。
 * 所以这里能如实区分的是：本机不支持 / 计划不可用 / 构造 ProxyConfig 抛异常 → false；
 * 配置真正下发完成 → true。Runnable 本身只代表「已下发」，不代表 Chromium 侧一定连得上代理，
 * 那是网络层的事，App 无法感知。
 */
object ProxyApplier {

    private val directExecutor: Executor = Executor { it.run() }

    @Volatile
    private var appliedPlan: ProxyPlan? = null

    fun isSupported(): Boolean = WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)

    /** 是否支持 reverse bypass（「只有名单里的域名走代理」的白名单形态，webkit 1.5.0+）。 */
    fun isReverseBypassSupported(): Boolean =
        isSupported() && WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE_REVERSE_BYPASS)

    /** 当前进程已生效（或已请求生效）的计划，诊断用。 */
    fun appliedPlan(): ProxyPlan? = appliedPlan

    /** 允许用户只填 host:port；没写协议时按 http 处理。 */
    fun normalize(spec: String): String? = ProxyRoute.normalizeSpec(spec)

    /**
     * 设置页用的即时开关（只有全局设置、不含站点级规则）。
     * 站点级计划由 [ProxyPlanGate.ensure] 在打开站点/批量签到/应用启动时重算并覆盖。
     *
     * @param onResult true = 已生效；false = 设备不支持、地址无效或配置不可用（此时不要声称代理已开）。
     */
    fun apply(
        enabled: Boolean,
        spec: String,
        onResult: (Boolean) -> Unit = {}
    ) {
        applyPlan(
            ProxyRoute.plan(
                sites = emptyList(),
                globalEnabled = enabled,
                globalSpec = spec,
                reverseBypassSupported = isReverseBypassSupported()
            ),
            onResult
        )
    }

    /**
     * 应用一份进程级代理计划。幂等：与当前已应用的计划相同则直接回调 true，不重复下发。
     * 必须在（或允许在）任意线程调用；回调线程由 Chromium 决定。
     */
    @Synchronized
    fun applyPlan(plan: ProxyPlan, onResult: (Boolean) -> Unit = {}) {
        if (!isSupported()) {
            // 不支持代理的设备本来就只有直连；「直连计划」算成功，「要代理」才算失败。
            onResult(plan is ProxyPlan.Direct)
            return
        }
        if (plan == appliedPlan) {
            onResult(plan !is ProxyPlan.Unavailable)
            return
        }
        if (plan is ProxyPlan.Unavailable) {
            // 明确失败：顺手清掉可能残留的旧配置，让状态回到可解释的「无代理」，但如实报 false。
            appliedPlan = plan
            runCatching {
                ProxyController.getInstance().clearProxyOverride(directExecutor) { }
            }
            onResult(false)
            return
        }
        if (plan is ProxyPlan.Proxy && plan.reverse && !isReverseBypassSupported()) {
            onResult(false)
            return
        }
        try {
            val controller = ProxyController.getInstance()
            when (plan) {
                ProxyPlan.Direct -> controller.clearProxyOverride(directExecutor) {
                    appliedPlan = plan
                    onResult(true)
                }

                is ProxyPlan.Proxy -> {
                    val builder = ProxyConfig.Builder().addProxyRule(plan.spec)
                    if (plan.reverse) builder.setReverseBypassEnabled(true)
                    plan.bypassHosts.forEach { host ->
                        ProxyRoute.bypassRulesFor(host).forEach { builder.addBypassRule(it) }
                    }
                    controller.setProxyOverride(builder.build(), directExecutor) {
                        appliedPlan = plan
                        onResult(true)
                    }
                }

                is ProxyPlan.Unavailable -> onResult(false)
            }
        } catch (t: Throwable) {
            // ProxyConfig.Builder 对非法地址/不支持的 scheme 会抛 IllegalArgumentException。
            onResult(false)
        }
    }

    /**
     * suspend 版：[applyPlan] + 等待 Chromium 回调，作为「改完配置再加载页面」的屏障。
     * 回调迟迟不来时按超时算失败，绝不无限挂住页面加载。
     */
    suspend fun applyPlanAwait(plan: ProxyPlan, timeoutMs: Long = 3_000): Boolean =
        withContext(Dispatchers.Main) {
            withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine { cont ->
                    applyPlan(plan) { ok -> if (cont.isActive) cont.resume(ok) }
                }
            } ?: false
        }
}

/**
 * 进程级代理计划的唯一入口。
 *
 * 调用时机（不要每站切一次）：打开站点详情/内置浏览器、批量签到开始、站点代理模式被修改之后。
 * 每次都重算「全部站点 + 全局设置」并幂等应用，代价是一次 Room 查询，可接受。
 */
object ProxyPlanGate {

    private val mutex = Mutex()

    /**
     * 重算并应用整份代理计划。
     * 返回 ok=false 时 [GateState.reason] 一定有值，调用方要如实提示；
     * 需要代理的站点应据此拒绝执行（不要静默直连）。
     */
    suspend fun ensure(context: Context): GateState {
        val app = context.applicationContext as? CheckinBoxApp
            ?: return GateState(false, null, false, "", "读取不到应用上下文，代理设置未生效")
        // db / settings 在 CheckinBoxApp 里是非空 lateinit（启动失败时 db 退回内存库、settings 用内存库的 Dao），
        // 所以这里不做 null 分支；真正要防的是「读站点失败」——那样逐站模式就丢了，必须如实报错而不是按全直连跑。
        val settings = app.settings
        val enabled = runCatching { settings.getBoolean(SettingsStore.KEY_PROXY_ENABLED) }.getOrDefault(false)
        val spec = runCatching { settings.getString(SettingsStore.KEY_PROXY_SPEC) }.getOrDefault("")
        val sitesResult = runCatching { app.db.siteDao().all() }
        if (sitesResult.isFailure) {
            return GateState(false, null, enabled, spec, "读不到站点代理设置，代理配置没有生效")
        }
        val sites = sitesResult.getOrDefault(emptyList())
        val plan = ProxyRoute.plan(
            sites = sites.map { SiteProxyRule(ProxyRoute.hostOf(it.url), it.proxyMode) },
            globalEnabled = enabled,
            globalSpec = spec,
            reverseBypassSupported = ProxyApplier.isReverseBypassSupported()
        )
        val ok = mutex.withLock { ProxyApplier.applyPlanAwait(plan) }
        return GateState(ok = ok, plan = plan, enabled = enabled, spec = spec, reason = null)
    }
}

/**
 * 一次 [ProxyPlanGate.ensure] 的结果。
 * 注意 enabled/spec 是**全局设置**，逐站判断请用 [ProxyRoute.resolve]。
 */
data class GateState(
    val ok: Boolean,
    val plan: ProxyPlan?,
    val enabled: Boolean,
    val spec: String,
    val reason: String?
) {
    /** 给用户看的失败原因；ok=true 时为 null。 */
    val failure: String?
        get() = when {
            ok -> null
            reason != null -> reason
            plan is ProxyPlan.Unavailable -> plan.reason
            plan is ProxyPlan.Proxy && !ProxyApplier.isSupported() -> "本机 WebView 不支持代理"
            else -> "代理配置没有生效"
        }
}
