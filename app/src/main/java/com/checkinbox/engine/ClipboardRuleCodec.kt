package com.checkinbox.engine

import kotlinx.serialization.json.Json
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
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

    // encodeDefaults 保证字段齐全，与 Firefox 书签里的 mk() 逐字节一致；
    // explicitNulls = false 让可选的 loginSpec 在没有值时整个字段不出现——
    // 否则录制规则会多出一段 "loginSpec":null，书签编码就对不上了。
    private val json = Json {
        encodeDefaults = true
        explicitNulls = false
    }

    /**
     * 零宽与格式类字符：聊天软件、输入法、网页复制都可能塞进来，用户在屏幕上完全看不见。
     * 它们不改变载荷内容，只是让 Base64 解码器直接抛异常。
     */
    private val INVISIBLE = charArrayOf(
        '\u200B', '\u200C', '\u200D', '\u2060', '\uFEFF', '\u00AD'
    )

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

        // 书签真实产出 719 个字符的 base64url（长度 mod 4 = 3，纯 [A-Za-z0-9_-]），
        // 但它要穿过聊天软件、输入法、系统剪贴板才能回到这里：软换行会把一行拆成几行，
        // 全角输入法会把字母数字变成全角，网页复制偶尔混入零宽字符。
        // 这些只影响「怎么解」，不影响「内容是什么」，所以先清洗再解码，
        // 而不是一遇到异常就让人回 Firefox 重录一遍。
        val payload = StringBuilder(text.length)
        var badChar: Char? = null
        var badIndex = -1
        var sawPadding = false
        var cursor = start + PREFIX.length
        while (cursor < text.length) {
            val ch = text[cursor]
            if (ch.isWhitespace() || ch in INVISIBLE) {
                cursor++
                continue
            }
            val folded = foldFullWidth(ch) ?: ch
            when {
                // 填充符只允许出现在末尾；出现在中间说明载荷被拼接或改坏过。
                folded == '=' -> {
                    sawPadding = true
                    cursor++
                }
                isBase64UrlChar(folded) -> {
                    if (sawPadding) {
                        badChar = ch
                        badIndex = cursor
                        break
                    }
                    payload.append(folded)
                    cursor++
                }
                else -> {
                    badChar = ch
                    badIndex = cursor
                    break
                }
            }
        }

        if (payload.isEmpty()) {
            val bad = badChar
            return if (bad != null) {
                Decoded(null, "剪贴板里的「" + describe(bad) + "」不属于录制结果（第 " +
                    (badIndex - start - PREFIX.length + 1) + " 个字符），请重新复制")
            } else {
                Decoded(null, "录制结果是空的")
            }
        }

        val body64 = payload.toString()
        val parsed = parse(body64)
        if (parsed.rule != null) return parsed
        // 载荷本身解不通时，若坏字符后面还跟着 base64url 内容，说明它是夹在载荷中间的，
        // 比「已损坏」更值得说的是「被改过」。
        if (badChar != null && hasBase64UrlAfter(text, cursor + 1)) {
            return Decoded(null, "录制结果中间混进了「" + describe(badChar) + "」（第 " +
                (badIndex - start - PREFIX.length + 1) + " 个字符），可能被聊天软件改过，请在 Firefox 里重新录制")
        }
        return parsed
    }

    /** 只做「载荷 → 规则」这一段，失败时给出能区分的中文原因。 */
    private fun parse(body64: String): Decoded {
        // 无填充 base64 的长度只可能是 mod 4 = 0/2/3；mod 4 = 1 表示最后一组不足 2 个字符，
        // 这是复制被截断的确定特征（Java 的报错 "Last unit does not have enough valid bits" 太抽象）。
        if (body64.length % 4 == 1) {
            return Decoded(null, "录制结果少了一截（只收到 " + body64.length + " 个字符），多半是没复制全，请回 Firefox 重新点一次书签")
        }
        val bytes = runCatching { Base64.getUrlDecoder().decode(body64) }.getOrNull()
            ?: return Decoded(null, "录制结果已损坏，请在 Firefox 里重新录制")
        val body = decodeUtf8(bytes)
            ?: return Decoded(null, "录制结果不是文本，请在 Firefox 里重新录制")
        return when (val checked = RuleValidator.validate(body)) {
            is RuleValidation.Ok -> Decoded(checked.rule, null)
            is RuleValidation.Invalid -> {
                val first = checked.errors.firstOrNull()
                Decoded(null, "录制结果没通过校验：" + (first?.let { it.field + " " + it.message } ?: "未知原因"))
            }
        }
    }

    /**
     * 严格 UTF-8 解码：默认的 String(bytes, UTF_8) 遇到坏字节只会替换成 U+FFFD 而不报错，
     * 于是错误被拖到 JSON 解析那一层，用户看到的是莫名其妙的「校验失败」。
     */
    private fun decodeUtf8(bytes: ByteArray): String? = runCatching {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    }.getOrNull()

    private fun isBase64UrlChar(c: Char): Boolean =
        c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '-' || c == '_'

    /** 全角字母数字与全角符号还原成半角；返回 null 表示这个字符不是全角变体。 */
    private fun foldFullWidth(c: Char): Char? = when (c) {
        in '\uFF10'..'\uFF19', in '\uFF21'..'\uFF3A', in '\uFF41'..'\uFF5A' ->
            (c.code - 0xFEE0).toChar()
        '\uFF0B' -> '+'
        '\uFF0D' -> '-'
        '\uFF0F' -> '/'
        '\uFF1D' -> '='
        '\uFF3F' -> '_'
        else -> null
    }

    /** 从 [from] 起（跳过空白/零宽）是否还残留 base64url 内容。 */
    private fun hasBase64UrlAfter(text: String, from: Int): Boolean {
        var i = from
        while (i < text.length) {
            val ch = text[i]
            if (!ch.isWhitespace() && ch !in INVISIBLE) {
                val folded = foldFullWidth(ch) ?: ch
                if (isBase64UrlChar(folded)) return true
            }
            i++
        }
        return false
    }

    /** 报错时把看不见的字符说清楚：可打印 ASCII 直接给字符，其余给码点。 */
    private fun describe(c: Char): String =
        if (c.code in 0x21..0x7E) c.toString() else String.format("U+%04X", c.code)
}
