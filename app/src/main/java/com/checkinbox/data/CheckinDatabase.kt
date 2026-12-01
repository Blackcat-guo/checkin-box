package com.checkinbox.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Site::class, Account::class, CheckinLog::class, Setting::class],
    version = 2,
    exportSchema = true
)
abstract class CheckinDatabase : RoomDatabase() {
    abstract fun siteDao(): SiteDao
    abstract fun accountDao(): AccountDao
    abstract fun logDao(): LogDao
    abstract fun settingDao(): SettingDao

    companion object {
        /**
         * v1 → v2：站点级代理模式（0 跟随全局 / 1 始终走代理 / 2 始终直连）。
         * 只新增一列、不改旧列；老数据默认 0（跟随全局），升级前后行为一致。
         * 禁止 destructive migration（AGENTS §5）：用户 Cookie 与签到记录不能丢。
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sites ADD COLUMN proxyMode INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun build(context: Context): CheckinDatabase =
            Room.databaseBuilder(context, CheckinDatabase::class.java, "checkin-box.db")
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
