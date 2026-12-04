package com.checkinbox.domain

import com.checkinbox.domain.LoginFlow.LoginField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginFlowTest {

    @Test
    fun fillScript_emptyFields_returnsEmptyJsString() {
        assertEquals("''", LoginFlow.fillScript(emptyList()))
    }

    @Test
    fun fillScript_escapesQuotesBackslashAndNewline() {
        // 用户名含双引号、反斜杠、换行，转义后仍可安全拼进脚本字符串字面量。
        val script = LoginFlow.fillScript(
            listOf(LoginField(selector = "input#u", value = "a\"b\\c\nd"))
        )
        assertTrue(script.startsWith("(function(){"))
        assertTrue(script.endsWith("})()"))
        assertTrue(script.contains("\\\""))
        assertTrue(script.contains("\\\\"))
        assertTrue(script.contains("\\n"))
        // 结果以 OK 结尾（单字段无 submit 项，直接成功）
        assertTrue(script.endsWith("return 'OK';})()"))
    }

    @Test
    fun fillScript_submitsLastSubmitField_andClicks() {
        val script = LoginFlow.fillScript(
            listOf(
                LoginField(selector = "#user", value = "tom"),
                LoginField(selector = "#pass", value = "secret"),
                LoginField(selector = "#submitBtn", submit = true)
            )
        )
        // jsString 会把 > 转成 \u003e，所以断言匹配选择器本体而不是含 '>' 的字面量
        assertTrue(script.contains("#user"))
        assertTrue(script.contains("#pass"))
        // 提交项不填 value，只作为最后 submitSelector 去 click
        assertTrue(script.contains("submitSelector"))
        assertTrue(script.endsWith("return 'OK';})()"))
    }

    @Test
    fun fillScript_singleFieldWithoutSubmit_hasNoSubmitSelector() {
        // 纯 JVM 只能验证生成的脚本形状：MISS 分支要在浏览器里 querySelector 找不到才会出现，
        // 这里能测的是「没有提交项就不生成 submitSelector 逻辑」。
        val script = LoginFlow.fillScript(listOf(LoginField(selector = "#only", value = "x")))
        assertTrue(script.contains("#only"))
        assertTrue(script.contains("var submitSelector=null;"))
        assertTrue(script.endsWith("return 'OK';})()"))
    }

    @Test
    fun looksLoggedIn_blankBody_isFalse() {
        assertFalse(LoginFlow.looksLoggedIn(""))
        assertFalse(LoginFlow.looksLoggedIn("   "))
    }

    @Test
    fun looksLoggedIn_loginKeywordWithoutLoggedInSignal_isFalse() {
        assertFalse(LoginFlow.looksLoggedIn("please login to continue"))
    }

    @Test
    fun looksLoggedIn_loggedOutSignal_isTrue() {
        assertTrue(LoginFlow.looksLoggedIn("欢迎回来，已登录，退出登录"))
    }

    @Test
    fun looksLoggedIn_loginPageSignal_withoutLoggedIn_isFalse() {
        assertFalse(LoginFlow.looksLoggedIn("请输入密码 或 账号或密码错误"))
    }

    @Test
    fun looksLoggedIn_bothSignals_prefersLoggedIn() {
        // 登录页提示与已登录提示同时命中时按 hasLoggedInSignal 返回 true。
        assertTrue(LoginFlow.looksLoggedIn("请输入密码，控制台"))
    }

    @Test
    fun detectLoginHint_blankBody() {
        assertEquals("页面内容为空，可能还没加载完", LoginFlow.detectLoginHint(""))
    }

    @Test
    fun detectLoginHint_captcha() {
        assertEquals("站点要求验证码，请在浏览器里手动完成登录", LoginFlow.detectLoginHint("请输入验证码"))
    }

    @Test
    fun detectLoginHint_wrongPassword() {
        assertEquals("账号或密码不正确，请检查后重试", LoginFlow.detectLoginHint("账号或密码不正确"))
    }

    @Test
    fun detectLoginHint_twoFactor() {
        assertEquals("站点要求两步验证，请在浏览器里手动完成", LoginFlow.detectLoginHint("需要两步验证"))
    }

    @Test
    fun detectLoginHint_sessionExpired() {
        assertEquals("登录状态已失效，需要重新登录", LoginFlow.detectLoginHint("登录已过期，请重新登录"))
    }

    @Test
    fun detectLoginHint_noSignal_returnsNull() {
        assertNull(LoginFlow.detectLoginHint("页面一切正常"))
    }

    @Test
    fun jsString_escapesControlAndHtmlChars() {
        assertEquals("\"a\\\\b\"", LoginFlow.jsString("a\\b"))
        assertEquals("\"a\\\"b\"", LoginFlow.jsString("a\"b"))
        assertEquals("\"a\\nb\"", LoginFlow.jsString("a\nb"))
        assertEquals("\"a\\u003cb\\u003e\"", LoginFlow.jsString("a<b>"))
        assertEquals("\"a\\u2028b\"", LoginFlow.jsString("a\u2028b"))
    }

    @Test
    fun clickScript_blankSelector_returnsEmptyJsString() {
        assertEquals("''", LoginFlow.clickScript(""))
        assertEquals("''", LoginFlow.clickScript("   "))
    }

    @Test
    fun clickScript_returnsContract() {
        val js = LoginFlow.clickScript("#login-github")
        assertTrue(js.startsWith("(function(){"))
        assertTrue(js.contains("document.querySelector"))
        assertTrue(js.contains("'MISS:'+s"))
        assertTrue(js.contains("return 'OK';"))
        assertTrue(js.endsWith("})()"))
    }

    @Test
    fun clickScript_escapesSelector() {
        val js = LoginFlow.clickScript("a[data-x=\"1\"]")
        assertTrue(js.contains("a[data-x=\\\"1\\\"]"))
    }

    @Test
    fun pageText_readsBodyInnerTextAndTruncates() {
        // 完成登录前用它取页面文字，再交给 detectLoginHint 判断是否还停在登录页。
        val js = LoginFlow.PAGE_TEXT
        assertTrue(js.isNotEmpty())
        assertTrue(js.contains("document.body"))
        assertTrue(js.contains("innerText"))
        // 截断长度必须小于 WebView eval 的体量上限，避免把整页 HTML 拖回主线程。
        assertTrue(js.contains("4000"))
    }
}
