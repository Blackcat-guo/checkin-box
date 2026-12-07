package com.checkinbox.engine

import com.checkinbox.data.CheckinStatus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B1：结果判定接入登录页特征识别。
 *
 * 判定顺序 already → success → needLogin → (登录页特征) → clicked → else。
 * 目标是：站点页面明确显示「需要登录」时，即使启发式已经点过元素，
 * 也判 NEED_LOGIN 而不是 UNKNOWN——这样重试策略才会停下来让用户去登录，
 * 而不是反复尝试签到。
 */
class ResultJudgeTest {

    private val spec = ResultSpec() // 默认：success=["签到成功","已签到"]，already=["今日已签到","明天再来","已经签到过"]，needLogin=["请登录","登录已过期","未登录"]

    // ① needLogin 关键词命中 → NeedLogin（不依赖 clicked）
    @Test
    fun `needLogin keyword hits - returns NeedLogin regardless of clicked`() {
        val r = ResultJudge.judge("请登录后继续操作", spec, clicked = true)
        assertEquals(CheckinStatus.NEED_LOGIN, r.status)
        assertEquals("页面提示需要登录", r.message)
    }

    // ② detectLoginHint 命中（密码错误）→ NeedLogin(对应提示)
    @Test
    fun `detectLoginHint password error - returns NeedLogin with hint`() {
        val r = ResultJudge.judge("账号或密码不正确，请检查后重试", spec, clicked = true)
        assertEquals(CheckinStatus.NEED_LOGIN, r.status)
        assertEquals("账号或密码不正确，请检查后重试", r.message)
    }

    // ②b detectLoginHint 命中（验证码）→ NeedLogin(对应提示)
    @Test
    fun `detectLoginHint captcha - returns NeedLogin with hint`() {
        val r = ResultJudge.judge("请输入验证码完成登录", spec, clicked = true)
        assertEquals(CheckinStatus.NEED_LOGIN, r.status)
        assertEquals("站点要求验证码，请在浏览器里手动完成登录", r.message)
    }

    // ③ 成功关键词命中（即使含 login）→ 仍 Success（优先级 success > 登录页特征）
    @Test
    fun `success keyword wins over login page feature`() {
        val r = ResultJudge.judge("签到成功，欢迎回来", spec, clicked = true)
        assertEquals(CheckinStatus.SUCCESS, r.status)
    }

    // ④ already 命中 → Already
    @Test
    fun `already keyword hits - returns Already`() {
        val r = ResultJudge.judge("今日已签到，明天再来", spec, clicked = true)
        assertEquals(CheckinStatus.ALREADY, r.status)
    }

    // ⑤ 纯登录页特征（无 clicked）→ NeedLogin
    @Test
    fun `login page feature without click - returns NeedLogin`() {
        val r = ResultJudge.judge("请登录后继续", spec, clicked = false)
        assertEquals(CheckinStatus.NEED_LOGIN, r.status)
    }

    // ⑥ 纯登录页特征 + clicked → NeedLogin（不是 Unknown）
    @Test
    fun `login page feature with click - returns NeedLogin not Unknown`() {
        val r = ResultJudge.judge("密码错误，请重试", spec, clicked = true)
        assertEquals(CheckinStatus.NEED_LOGIN, r.status)
        assertTrue(r.message.isNotBlank())
    }

    // ⑦ 正常文本（无登录特征）无 clicked → Failed
    @Test
    fun `no feature no click - returns Failed`() {
        val r = ResultJudge.judge("页面加载完成，等待用户操作", spec, clicked = false)
        assertEquals(CheckinStatus.FAILED, r.status)
    }

    // ⑧ 正常文本 + clicked → Unknown
    @Test
    fun `no feature with click - returns Unknown`() {
        val r = ResultJudge.judge("页面加载完成，等待用户操作", spec, clicked = true)
        assertEquals(CheckinStatus.UNKNOWN, r.status)
    }

    // ⑨ VERIFY 文案（人机验证）未点击也判 NeedLogin，并给「继续签到」指引
    @Test
    fun `verify text without click - returns NeedLogin with resume hint`() {
        val r = ResultJudge.judge("请完成人机验证后继续", spec, clicked = false)
        assertEquals(CheckinStatus.NEED_LOGIN, r.status)
        assertTrue("提示应指引用户去浏览器完成后继续：" + r.message, r.message.contains("继续签到"))
    }

    // ⑩ WAITING 文案 + 已点击 → Unknown，且提示说明页面仍在处理
    @Test
    fun `waiting text with click - returns Unknown`() {
        val r = ResultJudge.judge("签到处理中，请稍候", spec, clicked = true)
        assertEquals(CheckinStatus.UNKNOWN, r.status)
        assertTrue("等待类结果应说明仍在处理：" + r.message, r.message.contains("仍在处理"))
    }

    // ⑪ WAITING 文案但没点到任何东西 → 仍判 Failed（页脚常驻 loading 不误判）
    @Test
    fun `waiting text without click - stays Failed`() {
        val r = ResultJudge.judge("正在加载，请稍候", spec, clicked = false)
        assertEquals(CheckinStatus.FAILED, r.status)
    }

    // ⑫ 成功文案不被等待特征抢判
    @Test
    fun `success text wins over waiting text`() {
        val r = ResultJudge.judge("签到成功，页面正在加载", spec, clicked = true)
        assertEquals(CheckinStatus.SUCCESS, r.status)
    }
}
