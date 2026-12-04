package com.checkinbox.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SiteDao {
    @Query("SELECT * FROM sites ORDER BY sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<Site>>

    @Query("SELECT * FROM sites WHERE id = :id")
    suspend fun byId(id: Long): Site?

    @Query("SELECT * FROM sites ORDER BY sortOrder ASC, id ASC")
    suspend fun all(): List<Site>

    @Insert
    suspend fun insert(site: Site): Long

    @Update
    suspend fun update(site: Site)

    @Delete
    suspend fun delete(site: Site)
}

/** 每站点的累计次数与成功次数，用于规则库/站点列表展示。 */
data class SiteStats(val siteId: Long, val total: Int, val done: Int)

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts WHERE siteId = :siteId ORDER BY id ASC")
    fun observeBySite(siteId: Long): Flow<List<Account>>

    @Query("SELECT * FROM accounts WHERE siteId = :siteId ORDER BY id ASC")
    suspend fun bySite(siteId: Long): List<Account>

    @Query("SELECT * FROM accounts ORDER BY id ASC")
    suspend fun all(): List<Account>

    @Insert
    suspend fun insert(account: Account): Long

    @Update
    suspend fun update(account: Account)

    @Delete
    suspend fun delete(account: Account)
}

@Dao
interface LogDao {
    @Query("SELECT * FROM checkin_logs ORDER BY ts DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<CheckinLog>>

    @Query("SELECT * FROM checkin_logs WHERE ts >= :since ORDER BY ts DESC")
    fun observeSince(since: Long): Flow<List<CheckinLog>>

    @Query("SELECT siteId, COUNT(*) AS total, SUM(CASE WHEN status IN ('SUCCESS','ALREADY') THEN 1 ELSE 0 END) AS done FROM checkin_logs GROUP BY siteId")
    fun observeSiteStats(): Flow<List<SiteStats>>

    @Query("SELECT * FROM checkin_logs WHERE siteId = :siteId ORDER BY ts DESC LIMIT :limit")
    fun observeBySite(siteId: Long, limit: Int = 100): Flow<List<CheckinLog>>

    @Insert
    suspend fun insert(log: CheckinLog): Long

    @Query("DELETE FROM checkin_logs WHERE ts < :before")
    suspend fun deleteOlderThan(before: Long): Int

    @Query("DELETE FROM checkin_logs")
    suspend fun clearAll(): Int
}

@Dao
interface SettingDao {
    @Query("SELECT value FROM settings WHERE key = :key")
    fun observe(key: String): Flow<String?>

    @Query("SELECT value FROM settings WHERE key = :key")
    suspend fun get(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(setting: Setting)
}