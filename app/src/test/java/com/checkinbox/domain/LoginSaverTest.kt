package com.checkinbox.domain

import com.checkinbox.data.Account
import com.checkinbox.data.AccountDao
import com.checkinbox.data.LoginType
import com.checkinbox.data.Site
import com.checkinbox.security.CookieCipher
import com.checkinbox.webview.CookieCodec
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * R6 第②步：三种登录方式统一落库的规则（纯 JVM，不需要 Room / Android）。
 * 这里钉住的事：登录方式与账号名落库、脏值收敛、同标签更新而不是新增、空 Cookie 不写库、加密失败转中文异常。
 */
class LoginSaverTest {

    private val site = Site(id = 7L, name = "测试站", url = "https://example.com/checkin")
    private val cipher = CookieCipher(SecretKeySpec(ByteArray(32) { 3 }, "AES"))
    private val rawCookie = "session=abc123; theme=dark"

    /** 只用内存列表模拟 AccountDao；bySite 与 insert/update 的语义和 Room 实现一致。 */
    private class FakeAccountDao : AccountDao {
        val rows = MutableStateFlow<List<Account>>(emptyList())
        private var nextId = 1L
        var insertCalls = 0
        var updateCalls = 0

        override fun observeBySite(siteId: Long): Flow<List<Account>> =
            rows.map { list -> list.filter { it.siteId == siteId } }

        override suspend fun bySite(siteId: Long): List<Account> =
            rows.value.filter { it.siteId == siteId }

        override suspend fun all(): List<Account> = rows.value

        override suspend fun insert(account: Account): Long {
            insertCalls += 1
            val id = nextId++
            rows.value = rows.value + account.copy(id = id)
            return id
        }

        override suspend fun update(account: Account) {
            updateCalls += 1
            rows.value = rows.value.map { if (it.id == account.id) account else it }
        }

        override suspend fun delete(account: Account) {
            rows.value = rows.value.filterNot { it.id == account.id }
        }
    }

    @Test
    fun save_new_account_writes_login_type_name_and_timestamp() = runTest {
        val dao = FakeAccountDao()

        val saved = LoginSaver.save(
            dao, cipher, site, rawCookie,
            loginType = LoginType.PASSWORD,
            loginName = "alice",
            label = "小号",
            now = 1_700_000_000_000L
        )

        assertNotNull(saved)
        assertEquals(1, dao.rows.value.size)
        val row = dao.rows.value.single()
        assertEquals(LoginType.PASSWORD, row.loginType)
        assertEquals("alice", row.loginName)
        assertEquals("小号", row.label)
        assertEquals(1_700_000_000_000L, row.lastLoginAt)
        assertEquals(saved!!.id, row.id)
        assertEquals(CookieCodec.normalize(rawCookie), cipher.decrypt(requireNotNull(row.cookieCipher), site.id))
    }

    @Test
    fun save_without_label_derives_label_from_login_name() = runTest {
        val dao = FakeAccountDao()

        val saved = LoginSaver.save(dao, cipher, site, rawCookie, loginType = LoginType.PASSWORD, loginName = "bob")

        assertEquals("bob", saved!!.label)
        assertEquals("bob", dao.rows.value.single().label)
    }

    @Test
    fun save_without_name_or_label_falls_back_to_default_label() = runTest {
        val dao = FakeAccountDao()

        val saved = LoginSaver.save(dao, cipher, site, rawCookie, loginType = LoginType.COOKIE)

        assertEquals(LoginSaver.DEFAULT_LABEL, saved!!.label)
    }

    @Test
    fun derived_label_uses_given_label_first_and_truncates_long_names() {
        assertEquals("手填", LoginSaver.derivedLabel("someone", "  手填  "))
        assertEquals("默认账号", LoginSaver.derivedLabel(null, "   "))
        assertEquals(24, LoginSaver.derivedLabel("x".repeat(40), "").length)
    }

    @Test
    fun save_normalizes_dirty_login_type() = runTest {
        val dao = FakeAccountDao()

        val saved = LoginSaver.save(dao, cipher, site, rawCookie, loginType = 99, label = "甲")
        val saved2 = LoginSaver.save(dao, cipher, site, rawCookie, loginType = -1, label = "乙")

        assertEquals(LoginType.COOKIE, saved!!.loginType)
        assertEquals(LoginType.COOKIE, saved2!!.loginType)
    }

    @Test
    fun save_same_label_updates_existing_row_instead_of_adding() = runTest {
        val dao = FakeAccountDao()
        val first = LoginSaver.save(dao, cipher, site, rawCookie, loginType = LoginType.COOKIE, label = "默认账号", now = 111L)
        val fresh = "session=xyz789"
        val second = LoginSaver.save(
            dao, cipher, site, fresh,
            loginType = LoginType.OAUTH,
            oauthProvider = "github",
            label = "默认账号",
            now = 222L
        )

        assertEquals(1, dao.rows.value.size)
        assertEquals(1, dao.insertCalls)
        assertEquals(1, dao.updateCalls)
        assertEquals(first!!.id, second!!.id)
        val row = dao.rows.value.single()
        assertEquals(LoginType.OAUTH, row.loginType)
        assertEquals("github", row.oauthProvider)
        assertEquals(222L, row.lastLoginAt)
        assertEquals(CookieCodec.normalize(fresh), cipher.decrypt(requireNotNull(row.cookieCipher), site.id))
    }

    @Test
    fun save_blank_cookie_returns_null_and_writes_nothing() = runTest {
        val dao = FakeAccountDao()

        val saved = LoginSaver.save(dao, cipher, site, "   ", label = "空白")

        assertNull(saved)
        assertTrue(dao.rows.value.isEmpty())
        assertEquals(0, dao.insertCalls)
    }

    @Test
    fun save_encrypt_failure_becomes_chinese_cookie_save_exception() = runTest {
        val dao = FakeAccountDao()
        val broken = CookieCipher(keySupplier = { throw IllegalStateException("keystore gone") })

        try {
            LoginSaver.save(dao, broken, site, rawCookie, label = "坏密钥")
            fail("应当抛出 CookieSaveException")
        } catch (expected: CookieSaveException) {
            assertTrue(expected.message!!.contains("Cookie 加密失败"))
            assertEquals("keystore gone", expected.cause?.message)
        }
        assertTrue(dao.rows.value.isEmpty())
    }
}
