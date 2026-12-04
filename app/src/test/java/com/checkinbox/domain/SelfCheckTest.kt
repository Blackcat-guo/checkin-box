package com.checkinbox.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SelfCheckTest {

    private fun facts(
        keystoreReady: Boolean = true,
        webViewAvailable: Boolean = true,
        notificationAllowed: Boolean = true,
        scheduleEnabled: Boolean = true,
        reportCount: Int = 0,
        versionName: String = "0.8.0",
        crashCount: Int = 0,
    ) = SelfCheck.Facts(
        keystoreReady = keystoreReady,
        webViewAvailable = webViewAvailable,
        notificationAllowed = notificationAllowed,
        scheduleEnabled = scheduleEnabled,
        reportCount = reportCount,
        versionName = versionName,
        crashCount = crashCount,
    )

    @Test
    fun allGreen_hasNoProblems() {
        val items = SelfCheck.evaluate(facts())
        assertEquals(0, SelfCheck.problems(items))
        assertEquals(6, items.size)
    }

    @Test
    fun keystoreMissing_isFailure() {
        val items = SelfCheck.evaluate(facts(keystoreReady = false))
        val item = items.first { it.title == "Cookie 加密密钥" }
        assertEquals(SelfCheckItem.Status.FAIL, item.status)
        assertTrue(item.detail.contains("内存密钥"))
        assertEquals(1, SelfCheck.problems(items))
    }

    @Test
    fun webViewMissing_isFailure() {
        val items = SelfCheck.evaluate(facts(webViewAvailable = false))
        assertEquals(SelfCheckItem.Status.FAIL, items.first { it.title == "内置浏览器" }.status)
    }

    @Test
    fun permissionAndSchedule_areWarnings() {
        val items = SelfCheck.evaluate(facts(notificationAllowed = false, scheduleEnabled = false))
        assertEquals(SelfCheckItem.Status.WARN, items.first { it.title == "通知权限" }.status)
        assertEquals(SelfCheckItem.Status.WARN, items.first { it.title == "定时签到" }.status)
        assertEquals(2, SelfCheck.problems(items))
    }

    @Test
    fun crashReports_counted() {
        val items = SelfCheck.evaluate(facts(reportCount = 4, crashCount = 1))
        val item = items.first { it.title == "诊断记录" }
        assertEquals(SelfCheckItem.Status.WARN, item.status)
        assertTrue(item.detail.contains("4"))
        assertTrue(item.detail.contains("1 份是崩溃记录"))
    }

    @Test
    fun reportsWithoutCrash_isOk() {
        val items = SelfCheck.evaluate(facts(reportCount = 2))
        assertEquals(SelfCheckItem.Status.OK, items.first { it.title == "诊断记录" }.status)
    }
}
