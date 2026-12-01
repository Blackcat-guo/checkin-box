package com.checkinbox.engine

import kotlinx.serialization.json.Json
import java.util.Base64

/**
 * Firefox 书签录制结果的编解码。剪贴板里是一行 `CBOX1:<base64url(JSON)>`。
 *
 * 用 base64url 而不是裸 JSON：剪贴板里不会有换行/缩进被改动，也避免用户误改半个括号。
 * 解码后仍要过 [RuleValidator]——录制通道不享有任何豁免。
 */
object ClipboardRuleCodec {

    const val PREFIX = "CBOX1:"

    /** 单条规则上限 8KB：录制只产出一个点击动作，正常远小于这个数。 */
    const val MAX_CHARS = 8 * 1024

    data class Decoded(val rule: Rule?, val error: String?)

    private val json = Json { encodeDefaults = true }

    fun encode(rule: Rule): String {
        val body = json.encodeToString(Rule.serializer(), rule)
        return PREFIX + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(body.toByteArray(Charsets.UTF_8))
    }

    /** 任何一步失败都返回带原因的空结果，调用方直接展示 error 即可。 */
    fun decode(raw: String?): Decoded {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return Decoded(null, "剪贴板是空的")
        if (text.length > MAX_CHARS) return Decoded(null, "内容太长，不像是录制结果")
        val start = text.indexOf(PREFIX)
        if (start < 0) return Decoded(null, "剪贴板里没有录制结果")
        // 书签脚本源码里就有 "CBOX1:" 这个字面量。用户如果复制的是书签代码而不是录制结果，
        // 直接按 indexOf 截取只会解出一堆 JS，报「已损坏」——那是误导，要说清楚该怎么做。
        if (text.contains("javascript:") || text.contains("window.__cboxRec")) {
            return Decoded(null, "剪贴板里是书签代码。请先在 Firefox 里打开它，点一下目标按钮，再回来导入")
        }
        val payload = text.substring(start + PREFIX.length)
            .takeWhile { !it.isWhitespace() }
        if (payload.isEmpty()) return Decoded(null, "录制结果是空的")

        // 书签脚本产出的是 base64url；但用户可能从别处拷来标准 base64（含 + / =），
        // 这两种字母表只差三个符号，先归一化再解码，别让人因为一个 '+' 重录一遍。
        val normalized = payload
            .replace('+', '-')
            .replace('/', '_')
            .trimEnd('=')
        val bytes = runCatching { Base64.getUrlDecoder().decode(normalized) }.getOrNull()
            ?: return Decoded(null, "录制结果已损坏，请在 Firefox 里重新录制")
        val body = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull()
            ?: return Decoded(null, "录制结果不是文本")
        return when (val checked = RuleValidator.validate(body)) {
            is RuleValidation.Ok -> Decoded(checked.rule, null)
            is RuleValidation.Invalid -> {
                val first = checked.errors.firstOrNull()
                Decoded(null, "录制结果没通过校验：" + (first?.let { it.field + " " + it.message } ?: "未知原因"))
            }
        }
    }
}
