package com.checkinbox.engine

import com.checkinbox.data.Account
import com.checkinbox.data.Site
import com.checkinbox.webview.BrowserController
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * L1/L2 的执行器：把一条规则（或启发式）落到真实 WebView 上。
 * 判定逻辑一律委托给 [ResultJudge]，这里只负责"点没点到"和时序。
 */
class CheckinRunner(private val browser: BrowserController) {

    private val json = Json { ignoreUnknownKeys = true }

    /** 按规则执行。规则为空时走启发式。 */
    suspend fun run(site: Site, rule: Rule?, account: Account? = null): CheckinResult {
        val loaded = browser.load(site.url)
        if (!loaded) return CheckinResult.Failed("页面加载超时，检查网络或代理设置")
        if (account?.cookieCipher != null) {
            // Cookie 已由调用方写回 WebView；这里只等待页面完成一次导航。
            delay(300)
        }

        val loginCheck = rule?.loginCheck
        if (loginCheck != null && loginCheck.selectors.isNotEmpty()) {
            val missing = loginCheck.selectors.any { selector ->
                browser.eval(DomScript.exists(selector)) != "true"
            }
            if (missing) {
                return CheckinResult.NeedLogin("页面缺少登录态元素，请在浏览器里重新登录")
            }
        }

        return if (rule == null || rule.actions.isEmpty()) {
            heuristic(site, rule?.fallback?.keywords ?: Fallback().keywords, rule?.timeoutMs ?: 15_000)
        } else {
            executeActions(rule)
        }
    }

    private suspend fun executeActions(rule: Rule): CheckinResult {
        var clicked = false
        rule.actions.forEach { action ->
            when (action.type) {
                ActionType.CLICK -> {
                    val out = browser.eval(DomScript.clickSelector(action.selector))
                    if (out == "OK") {
                        clicked = true
                    } else if (!action.optional) {
                        return CheckinResult.Failed("选择器没匹配到元素：" + action.selector)
                    }
                    delay(600)
                }
                ActionType.WAIT -> delay(action.ms.coerceIn(0, 60_000))
                ActionType.SCROLL -> browser.eval(DomScript.scrollBy(action.ms.toInt()))
                ActionType.INPUT -> {
                    val out = browser.eval(DomScript.inputSelector(action.selector, action.value))
                    if (out != "OK" && !action.optional) {
                        return CheckinResult.Failed("输入框没找到：" + action.selector)
                    }
                }
                ActionType.READ_TEXT -> Unit
            }
        }
        delay(1_200)
        val body = browser.eval(DomScript.READ_BODY)
        return ResultJudge.judge(body, rule.result, clicked)
    }

    /** L2 启发式：采集候选 → 打分 → 点最高分 → 观察 3 秒。 */
    suspend fun heuristic(site: Site, keywords: List<String>, timeoutMs: Long): CheckinResult {
        val raw = browser.eval(DomScript.COLLECT_CANDIDATES)
        val candidates = parseCandidates(raw)
        val best = HeuristicScorer.scoreAll(candidates, keywords).firstOrNull()
            ?: return CheckinResult.Failed("页面上没有找到像签到入口的可点元素")
        val clicked = browser.eval(DomScript.clickIndex(best.candidate.key.toIntOrNull() ?: -1)) == "OK"
        if (!clicked) return CheckinResult.Failed("点击签到入口失败，元素可能已失效")
        delay(3_000)
        val body = browser.eval(DomScript.READ_BODY)
        return ResultJudge.judge(body, ResultSpec(), true)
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
}
