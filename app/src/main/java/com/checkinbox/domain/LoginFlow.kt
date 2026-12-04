package com.checkinbox.domain

/**
 * 登录流程的纯逻辑部分：把「填哪个框、填什么、点哪颗按钮」翻译成注入脚本，
 * 以及从页面文字里判断「这是不是已经登进去了」。
 *
 * 刻意不依赖 Android：这样登录自动化的关键部分能在 JVM 单测里跑，
 * 以后换引擎（WebView / Custom Tabs / 接口）也能复用同一套判定。
 *
 * 安全约定：填进去的密码只在这一次脚本里出现，不写库、不打日志、不进规则 JSON。
 */
object LoginFlow {

    /** 一次填表项。[submit] = true 表示这一项是提交按钮（value 忽略）。 */
    data class LoginField(
        val selector: String,
        val value: String = "",
        val submit: Boolean = false
    )

    /** 「已经登录」的弱信号：页面上出现通常说明登录态有效。只作提示，不作唯一判据。 */
    private val LOGGED_IN_HINTS = listOf(
        "退出", "退出登录", "登出", "注销", "个人中心", "我的账户", "控制台",
        "logout", "log out", "sign out", "signout", "my account"
    )

    /** 「还在登录页」的强信号：命中就不该判定为登录成功。 */
    private val LOGIN_PAGE_HINTS = listOf(
        "请输入密码", "密码错误", "账号或密码", "登录失败", "验证码",
        "password", "sign in", "log in", "login"
    )

    /**
     * 生成填表脚本。脚本执行结果：
     * - "OK" 全部字段填好并点了提交；
     * - "MISS:<selector>" 某个选择器在页面上找不到（页面没加载完 / 规则过期）。
     */
    fun fillScript(fields: List<LoginField>): String {
        if (fields.isEmpty()) return "''"
        val items = fields.joinToString(",") { field ->
            val submitFlag = if (field.submit) "true" else "false"
            "{\"s\":" + jsString(field.selector) +
                ",\"v\":" + jsString(field.value) +
                ",\"m\":" + submitFlag + "}"
        }
        return "(function(){" +
            "var items=[" + items + "];" +
            "for(var i=0;i<items.length;i++){" +
            "var it=items[i];" +
            "if(it.m) continue;" +
            "var el=document.querySelector(it.s);" +
            "if(!el) return 'MISS:'+it.s;" +
            "try{ el.focus(); }catch(e){}" +
            "if('value' in el){ el.value=it.v; } else { el.textContent=it.v; }" +
            "try{ el.dispatchEvent(new Event('input',{bubbles:true}));" +
            "el.dispatchEvent(new Event('change',{bubbles:true})); }catch(e){}" +
            "}" +
            "var submitSelector=null;" +
            "for(var j=0;j<items.length;j++){ if(items[j].m) submitSelector=items[j].s; }" +
            "if(submitSelector){" +
            "var btn=document.querySelector(submitSelector);" +
            "if(!btn) return 'MISS:'+submitSelector;" +
            "try{ btn.click(); }catch(e){ return 'MISS:'+submitSelector; }" +
            "}" +
            "return 'OK';" +
            "})()"
    }

    /**
     * 生成「点一下某个元素」的脚本。用于第三方登录：先点开提供商按钮，再让用户在弹出的授权页里自己完成。
     * 执行结果："OK" 已触发；"MISS:<selector>" 没找到元素。
     */
    fun clickScript(selector: String): String {
        if (selector.isBlank()) return "''"
        return "(function(){" +
            "var s=" + jsString(selector) + ";" +
            "var el=document.querySelector(s);" +
            "if(!el) return 'MISS:'+s;" +
            "try{ el.scrollIntoView({block:'center'}); }catch(e){}" +
            "try{ el.click(); }catch(e){ return 'MISS:'+s; }" +
            "return 'OK';" +
            "})()"
    }

    /**
     * 页面看起来像已登录吗？两个信号同时用：
     * 命中「还在登录页」的关键词就更保守地判否，避免把登录页的 login 当成已登录。
     */
    fun looksLoggedIn(body: String): Boolean {
        if (body.isBlank()) return false
        val lower = body.lowercase()
        val hasLoginPageSignal = LOGIN_PAGE_HINTS.any { lower.contains(it.lowercase()) }
        val hasLoggedInSignal = LOGGED_IN_HINTS.any { lower.contains(it.lowercase()) }
        if (hasLoginPageSignal && !hasLoggedInSignal) return false
        return hasLoggedInSignal
    }

    /** 需要用户手动处理时的提示语；返回 null 表示没抓到明确线索。 */
    fun detectLoginHint(body: String): String? {
        if (body.isBlank()) return "页面内容为空，可能还没加载完"
        val lower = body.lowercase()
        return when {
            lower.contains("验证码") || lower.contains("captcha") || lower.contains("滑块") ->
                "站点要求验证码，请在浏览器里手动完成登录"
            lower.contains("密码错误") || lower.contains("账号或密码") || lower.contains("incorrect") ->
                "账号或密码不正确，请检查后重试"
            lower.contains("两步") || lower.contains("2fa") ->
                "站点要求两步验证，请在浏览器里手动完成"
            lower.contains("登录已过期") || lower.contains("请登录") || lower.contains("未登录") ->
                "登录状态已失效，需要重新登录"
            else -> null
        }
    }

    /** 读取当前页面正文文本的 JS 脚本，供「完成」时判断页面是否还像登录页。 */
    const val PAGE_TEXT: String = "(function(){var t=document.body?document.body.innerText:'';return t?t.substring(0,4000):''})()"

    /** JS 字符串字面量转义：反斜杠、引号、换行与 U+2028/2029 都要处理，否则脚本语法错。 */
    fun jsString(raw: String): String {
        val sb = StringBuilder(raw.length + 8)
        sb.append('"')
        for (ch in raw) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\u2028' -> sb.append("\\u2028")
                '\u2029' -> sb.append("\\u2029")
                '<' -> sb.append("\\u003c")
                '>' -> sb.append("\\u003e")
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
