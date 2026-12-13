package com.checkinbox.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WaitHintTest {

    @Test
    fun `waiting copy is recognised`() {
        assertEquals(WaitKind.WAITING, WaitHint.kindOf("正在处理，请稍候"))
        assertEquals(WaitKind.WAITING, WaitHint.kindOf("排队中，前面还有 3 人"))
        assertEquals(WaitKind.WAITING, WaitHint.kindOf("加载中 loading..."))
    }

    @Test
    fun `verify copy is recognised`() {
        assertEquals(WaitKind.VERIFY, WaitHint.kindOf("请完成人机验证"))
        assertEquals(WaitKind.VERIFY, WaitHint.kindOf("安全验证未通过"))
        assertEquals(WaitKind.VERIFY, WaitHint.kindOf("Cloudflare 校验中"))
    }

    @Test
    fun `plain success copy is not a wait hint`() {
        assertNull(WaitHint.kindOf("签到成功，获得 5 天"))
        assertNull(WaitHint.kindOf("今日已签到，明天再来"))
    }

    @Test
    fun `login failure copy is not a wait hint`() {
        // 登录类文案由 LoginFlow.detectLoginHint 负责，这里不得抢判。
        assertNull(WaitHint.kindOf("登录已过期，请重新登录"))
        assertNull(WaitHint.kindOf("账号或密码不正确"))
    }

    @Test
    fun `blank input is not a wait hint`() {
        assertNull(WaitHint.kindOf(""))
        assertNull(WaitHint.kindOf("   "))
        assertNull(WaitHint.resultOf(""))
    }

    @Test
    fun `mixed chinese and english copy is recognised case insensitively`() {
        assertEquals(WaitKind.WAITING, WaitHint.kindOf("Processing your request, LOADING"))
        assertEquals(WaitKind.VERIFY, WaitHint.kindOf("Please wait — RECAPTCHA"))
    }

    @Test
    fun `verify wins when both kinds appear`() {
        assertEquals(WaitKind.VERIFY, WaitHint.kindOf("正在处理中，请完成滑动验证"))
    }

    @Test
    fun `resultOf maps kinds to existing statuses`() {
        val verify = WaitHint.resultOf("请完成人机验证")
        assertNotNull(verify)
        assertTrue(verify is CheckinResult.NeedLogin)
        assertTrue("提示要指向顶栏那个按钮：" + verify!!.message, verify.message.contains("继续"))

        val waiting = WaitHint.resultOf("正在处理，请稍候")
        assertNotNull(waiting)
        assertTrue(waiting is CheckinResult.Unknown)
        assertTrue(waiting!!.message.contains("仍在处理"))
    }

    @Test
    fun `hint text is user actionable`() {
        assertTrue(WaitHint.hintText(WaitKind.VERIFY).contains("浏览器"))
        assertTrue(WaitHint.hintText(WaitKind.WAITING).contains("处理"))
    }

    // 批量清单/详情页只对「要人过验证」显示接力入口，登录失效的提示不能误开这个口子。
    @Test
    fun `isVerifyHint matches only the verify sentence`() {
        assertTrue(WaitHint.isVerifyHint(WaitHint.hintText(WaitKind.VERIFY)))
        assertFalse(WaitHint.isVerifyHint(WaitHint.hintText(WaitKind.WAITING)))
        assertFalse(WaitHint.isVerifyHint("验证码错误，请重新登录"))
        assertFalse(WaitHint.isVerifyHint(null))
    }
}
