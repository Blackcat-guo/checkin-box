package com.checkinbox.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [Site::class, Account::class, CheckinLog::class, Setting::class],
    version = 1,
    exportSchema = true
)
abstract class CheckinDatabase : RoomDatabase() {
    abstract fun siteDao(): SiteDao
    abstract fun accountDao(): AccountDao
    abstract fun logDao(): LogDao
    abstract fun settingDao(): SettingDao

    companion object {
        fun build(context: Context): CheckinDatabase =
            Room.databaseBuilder(context, CheckinDatabase::class.java, "checkin-box.db")
                .build()
    }
}
