package com.checkinbox.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountEntityTest {

    @Test
    fun normalizedLoginType_keepsValidValues() {
        assertEquals(LoginType.COOKIE, LoginType.normalizedLoginType(LoginType.COOKIE))
        assertEquals(LoginType.PASSWORD, LoginType.normalizedLoginType(LoginType.PASSWORD))
        assertEquals(LoginType.OAUTH, LoginType.normalizedLoginType(LoginType.OAUTH))
    }

    @Test
    fun normalizedLoginType_fallsBackDirtyValuesToCookie() {
        assertEquals(LoginType.COOKIE, LoginType.normalizedLoginType(99))
        assertEquals(LoginType.COOKIE, LoginType.normalizedLoginType(-1))
        assertEquals(LoginType.COOKIE, LoginType.normalizedLoginType(3))
    }

    @Test
    fun displayName_mapsThreeStates() {
        assertEquals("账号密码", LoginType.displayName(LoginType.PASSWORD))
        assertEquals("第三方登录", LoginType.displayName(LoginType.OAUTH))
        assertEquals("Cookie", LoginType.displayName(LoginType.COOKIE))
    }

    @Test
    fun displayName_dirtyValueShowsCookie() {
        assertEquals("Cookie", LoginType.displayName(42))
    }

    @Test
    fun account_defaultLoginType_isCookie() {
        val account = Account(siteId = 1, label = "默认")
        assertEquals(LoginType.COOKIE, account.loginType)
        assertNull2(account.loginName)
        assertNull2(account.oauthProvider)
        assertNull2(account.lastLoginAt)
    }

    @Test
    fun account_equals_comparesLoginFields() {
        val base = Account(siteId = 1, label = "号")
        val password = base.copy(loginType = LoginType.PASSWORD, loginName = "tom")
        val oauth = base.copy(loginType = LoginType.OAUTH, oauthProvider = "github")
        assertNotEquals(base, password)
        assertNotEquals(base, oauth)
        assertNotEquals(password, oauth)
        assertEquals(password, password.copy(loginType = LoginType.PASSWORD, loginName = "tom"))
    }

    @Test
    fun account_equals_ignoresCookieCipher() {
        val a = Account(siteId = 1, label = "号", cookieCipher = byteArrayOf(1, 2, 3))
        val b = Account(siteId = 1, label = "号", cookieCipher = byteArrayOf(9, 9))
        assertEquals(a, b)
    }

    @Test
    fun account_hashCode_usesOnlyId() {
        val a = Account(id = 5, siteId = 1, label = "号", loginType = LoginType.PASSWORD)
        val b = Account(id = 5, siteId = 2, label = "别的号", loginType = LoginType.OAUTH)
        assertEquals(a.hashCode(), b.hashCode())
    }

    private fun assertNull2(v: Any?) {
        org.junit.Assert.assertNull(v)
    }
}
