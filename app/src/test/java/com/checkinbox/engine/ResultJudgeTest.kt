package com.checkinbox.engine

import com.checkinbox.data.CheckinStatus
import com.checkinbox.domain.SettlePolicy

import kotlinx.coroutines.runBlocking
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

    // ⑨ VERIFY 文案（人机验证）未点击也判 NeedLogin，并给「继续」接力指引
    @Test
    fun `verify text without click - returns NeedLogin with resume hint`() {
        val r = ResultJudge.judge("请完成人机验证后继续", spec, clicked = false)
        assertEquals(CheckinStatus.NEED_LOGIN, r.status)
        assertTrue("提示应指引用户去浏览器完成后继续：" + r.message, r.message.contains("继续"))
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

    // R11 ⑬ 规则显式关掉等待（attempts = 0）：不重读，read 根本不会被调用
    @Test
    fun `judgeWithSettle explicit zero attempts - does not reread`() = runBlocking {
        var reads = 0
        val r = ResultJudge.judgeWithSettle(
            "页面加载完成，等待用户操作", spec, clicked = true,
            // 显式关掉等待（规则里写 attempts = 0）时，与 R10 行为一致：只判一次。
            settle = SettleSpec(attempts = 0, intervalMs = 0),
            read = { reads++; "签到成功" }
        )
        assertEquals(CheckinStatus.UNKNOWN, r.status)
        assertEquals("重读不应发生", 0, reads)
    }

    // R11 ⑭ 首次 UNKNOWN、重读拿到成功文案 → Success（重读真的生效）
    @Test
    fun `judgeWithSettle rereads on unknown - returns Success`() = runBlocking {
        val r = ResultJudge.judgeWithSettle(
            "页面加载完成，等待用户操作", spec, clicked = true,
            settle = SettleSpec(attempts = 2, intervalMs = 10),
            read = { "签到成功，已为你记录" }
        )
        assertEquals(CheckinStatus.SUCCESS, r.status)
    }

    // R11 ⑮ 首次就是 Success：立即返回，read 不该被调用
    @Test
    fun `judgeWithSettle first success - does not reread`() = runBlocking {
        var reads = 0
        val r = ResultJudge.judgeWithSettle(
            "签到成功", spec, clicked = true,
            settle = SettleSpec(attempts = 2, intervalMs = 10),
            read = { reads++; "页面加载完成" }
        )
        assertEquals(CheckinStatus.SUCCESS, r.status)
        assertEquals("结果已明确时不应重读", 0, reads)
    }

    // R11 ⑯ 重读次数用尽仍 UNKNOWN → Unknown，文案用 SettlePolicy 的等待话术
    @Test
    fun `judgeWithSettle exhausted unknown - returns wait text`() = runBlocking {
        val r = ResultJudge.judgeWithSettle(
            "页面加载完成，等待用户操作", spec, clicked = true,
            settle = SettleSpec(attempts = 2, intervalMs = 10),
            read = { "处理中，请稍候" }
        )
        assertEquals(CheckinStatus.UNKNOWN, r.status)
        assertEquals(SettlePolicy.waitText(2, 10), r.message)
        assertTrue("等待话术应说明等了多久：" + r.message, r.message.contains("等待"))
    }

    // R11 ⑰ 登录失败文案与验证文案同时出现 → 按登录处理（登录特征更具体，优先于验证特征）
    @Test
    fun `login failure text wins over verify text`() {
        val r = ResultJudge.judge("登录已过期，请完成人机验证后继续", spec, clicked = true)
        assertEquals(CheckinStatus.NEED_LOGIN, r.status)
        assertTrue("登录特征应优先，提示应是登录口径：" + r.message, r.message.contains("登录"))
        assertTrue("不应把用户引向接力入口：" + r.message, !WaitHint.isVerifyHint(r.message))
    }

    // R11 ⑱ 等待文案经重读拿到成功 → 重读循环里提前收工，不再读满次数
    @Test
    fun `judgeWithSettle stops rereading once result is definite`() = runBlocking {
        val reads = mutableListOf<String>()
        val r = ResultJudge.judgeWithSettle(
            "排队中，请稍候", spec, clicked = true,
            settle = SettleSpec(attempts = 3, intervalMs = 5),
            read = { reads += "x"; "签到成功" }
        )
        assertEquals(CheckinStatus.SUCCESS, r.status)
        assertEquals("成功出现后应立即停，只多读一次：" + reads.size, 1, reads.size)
    }
}
