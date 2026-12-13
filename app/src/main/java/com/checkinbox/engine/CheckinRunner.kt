package com.checkinbox.engine

import com.checkinbox.data.Account
import com.checkinbox.data.Site
import com.checkinbox.diag.CrashLogger
import com.checkinbox.domain.PacePolicy
import com.checkinbox.domain.SettlePolicy
import com.checkinbox.webview.BrowserController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Random

/**
 * L1/L2 的执行器：把一条规则（或启发式）落到真实 WebView 上。
 * 判定逻辑一律委托给 [ResultJudge]，这里只负责"点没点到"和时序。
 *
 * 防御要点（闪退排查结论）：evaluateJavascript 的回调在页面被销毁、渲染进程崩溃、
 * 或者 WebView 已经被 destroy 之后**可能永远不触发**。裸等会把这个协程永久挂起，
 * 表现是"签到一直转圈"，用户再点别的就可能撞上后续的 native 崩溃。
 * 所以所有脚本调用都包了超时，超时按"这一步失败"处理并留证。
 */
class CheckinRunner(private val browser: BrowserController) {

    private val json = Json { ignoreUnknownKeys = true }

    /** 动作停顿抖动的随机源：进程级复用一个实例即可，无需加密强度。 */
    private val random = Random()

    /**
     * 执行一次签到。规则为空时走启发式。
     *
     * reload=false 用于「用户刚过完人机验证」的接力：页面已经开着，
     * 不能再 load 一次（会把刚解开的验证状态冲掉），直接在现有会话上重跑规则。
     */
    suspend fun run(site: Site, rule: Rule?, account: Account? = null, reload: Boolean = true): CheckinResult {
        CrashLogger.breadcrumb("CheckinRunner.run 开始 site=" + site.id)
        if (reload) {
            val loaded = browser.load(site.url)
            if (!loaded) return CheckinResult.Failed("页面加载超时，检查网络或代理设置")
        }
        if (account?.cookieCipher != null) {
            // Cookie 已由调用方写回 WebView；这里只等待页面完成一次导航。
            delay(300)
        }

        val loginCheck = rule?.loginCheck
        if (loginCheck != null && loginCheck.selectors.isNotEmpty()) {
            val missing = loginCheck.selectors.any { selector ->
                eval(DomScript.exists(selector)) != "true"
            }
            if (missing) {
                return CheckinResult.NeedLogin("页面缺少登录态元素，请在浏览器里重新登录")
            }
        }

        return if (rule == null || rule.actions.isEmpty()) {
            heuristic(site, rule?.fallback?.keywords ?: Fallback().keywords, rule?.timeoutMs ?: 15_000, rule?.settle)
        } else {
            executeActions(rule, PacePolicy.actionDelayMs(site.actionDelayMs))
        }
    }

    private suspend fun executeActions(rule: Rule, actionDelayMs: Int): CheckinResult {
        var clicked = false
        rule.actions.forEach { action ->
            when (action.type) {
                ActionType.CLICK -> {
                    val out = eval(DomScript.clickSelector(action.selector))
                    if (out == "OK") {
                        clicked = true
                    } else if (!action.optional) {
                        return CheckinResult.Failed("选择器没匹配到元素：" + action.selector)
                    }
                    delay(PacePolicy.jitteredActionDelayMs(actionDelayMs, random).toLong())
                }
                ActionType.WAIT -> delay(action.ms.coerceIn(0, 60_000))
                ActionType.SCROLL -> eval(DomScript.scrollBy(action.ms.toInt()))
                ActionType.INPUT -> {
                    val out = eval(DomScript.inputSelector(action.selector, action.value))
                    if (out != "OK" && !action.optional) {
                        return CheckinResult.Failed("输入框没找到：" + action.selector)
                    }
                }
                ActionType.READ_TEXT -> Unit
            }
        }
        delay(1_200)
        val body = eval(DomScript.READ_BODY).orEmpty()
        return ResultJudge.judgeWithSettle(body, rule.result, clicked, rule.settle) { eval(DomScript.READ_BODY).orEmpty() }
    }

    /** L2 启发式：采集候选 → 打分 → 点最高分 → 观察 3 秒。 */
    /** 等待重读的等待策略（R11）：规则没配 settle 时传 null，行为与原来一致。 */
    suspend fun heuristic(site: Site, keywords: List<String>, timeoutMs: Long, settle: SettleSpec? = null): CheckinResult {
        val raw = eval(DomScript.COLLECT_CANDIDATES).orEmpty()
        val candidates = parseCandidates(raw)
        val best = HeuristicScorer.scoreAll(candidates, keywords).firstOrNull()
            ?: return CheckinResult.Failed("页面上没有找到像签到入口的可点元素")
        val clicked = eval(DomScript.clickIndex(best.candidate.key.toIntOrNull() ?: -1)) == "OK"
        if (!clicked) return CheckinResult.Failed("点击签到入口失败，元素可能已失效")
        delay(3_000)
        val body = eval(DomScript.READ_BODY).orEmpty()
        return ResultJudge.judgeWithSettle(body, ResultSpec(), true, settle) { eval(DomScript.READ_BODY).orEmpty() }
    }

    /**
     * 带超时的脚本执行：null = 超时或执行异常（调用方按失败处理）。
     * 取消必须原样抛出，否则"停止批量签到"会变成一个个失败项继续跑完。
     */
    private suspend fun eval(script: String, timeoutMs: Long = EVAL_TIMEOUT_MS): String? {
        return try {
            val out = withTimeoutOrNull(timeoutMs) { browser.eval(script) }
            if (out == null) {
                CrashLogger.event("engine", "页面脚本执行超时（" + timeoutMs + "ms）", null)
            }
            out
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CrashLogger.event("engine", "页面脚本执行异常", e)
            null
        }
    }

    fun parseCandidates(raw: String): List<HeuristicScorer.Candidate> {
        if (raw.isBlank()) return emptyList()
        return try {
            json.parseToJsonElement(raw).jsonArray.map { element ->
                val obj = element.jsonObject
                HeuristicScorer.Candidate(
                    key = obj["key"]?.jsonPrimitive?.content ?: "",
                    text = obj["text"]?.jsonPrimitive?.content ?: "",
                    tag = obj["tag"]?.jsonPrimitive?.content ?: "",
                    inFirstScreen = obj["inFirstScreen"]?.jsonPrimitive?.content == "true",
                    widthDp = obj["widthDp"]?.jsonPrimitive?.content?.toFloatOrNull() ?: 0f,
                    heightDp = obj["heightDp"]?.jsonPrimitive?.content?.toFloatOrNull() ?: 0f,
                    iconLike = obj["iconLike"]?.jsonPrimitive?.content == "true",
                    inForm = obj["inForm"]?.jsonPrimitive?.content == "true",
                    insideNav = obj["insideNav"]?.jsonPrimitive?.content == "true"
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private companion object {
        /** 单条脚本最多等 8 秒：正常 DOM 操作是毫秒级，等不到就是页面已经不可用了。 */
        const val EVAL_TIMEOUT_MS = 8_000L
    }
}
