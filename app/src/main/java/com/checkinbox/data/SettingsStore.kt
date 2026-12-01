package com.checkinbox.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 设置项的唯一入口：键名集中在这里，避免各处写裸字符串。 */
class SettingsStore(private val dao: SettingDao) {

    fun observeBoolean(key: String, default: Boolean = false): Flow<Boolean> =
        dao.observe(key).map { it?.toBooleanStrictOrNull() ?: default }

    fun observeString(key: String, default: String = ""): Flow<String> =
        dao.observe(key).map { it ?: default }

    suspend fun getBoolean(key: String, default: Boolean = false): Boolean =
        dao.get(key)?.toBooleanStrictOrNull() ?: default

    suspend fun getString(key: String, default: String = ""): String =
        dao.get(key) ?: default

    suspend fun putBoolean(key: String, value: Boolean) = dao.put(Setting(key, value.toString()))

    suspend fun putString(key: String, value: String) = dao.put(Setting(key, value))

    companion object {
        const val KEY_PROXY_ENABLED = "proxy_enabled"
        const val KEY_PROXY_SPEC = "proxy_spec"
        const val KEY_BIOMETRIC_LOCK = "biometric_lock"
        const val KEY_ONBOARDED = "onboarded"
        const val KEY_SCHEDULE_ENABLED = "schedule_enabled"
        const val KEY_SCHEDULE_HOUR = "schedule_hour"
    }
}
