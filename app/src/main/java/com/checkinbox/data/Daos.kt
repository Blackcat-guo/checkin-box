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

    @Query("SELECT * FROM checkin_logs WHERE siteId = :siteId ORDER BY ts DESC LIMIT :limit")
    fun observeBySite(siteId: Long, limit: Int = 100): Flow<List<CheckinLog>>

    @Insert
    suspend fun insert(log: CheckinLog): Long

    @Query("DELETE FROM checkin_logs WHERE ts < :before")
    suspend fun deleteOlderThan(before: Long): Int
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