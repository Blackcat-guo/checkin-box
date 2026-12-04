package com.checkinbox.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Site::class, Account::class, CheckinLog::class, Setting::class],
    version = 4,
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

        /**
         * v2 → v3：账号登录方式（Cookie / 账号密码 / OAuth）。
         * 四列全部可空或带默认值，老账号升级后是 loginType=0（Cookie），行为不变。
         * 密码永不落库：这里只有 loginName（账号名）与 oauthProvider（来源标识）。
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE accounts ADD COLUMN loginType INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE accounts ADD COLUMN loginName TEXT")
                db.execSQL("ALTER TABLE accounts ADD COLUMN oauthProvider TEXT")
                db.execSQL("ALTER TABLE accounts ADD COLUMN lastLoginAt INTEGER")
            }
        }

        /**
         * v3 → v4：站内节奏（最小间隔 / 动作停顿）。两列都 NOT NULL DEFAULT，
         * 老站点升级后 minIntervalMinutes=0（不限制）、actionDelayMs=800（默认人味停顿）。
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sites ADD COLUMN minIntervalMinutes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sites ADD COLUMN actionDelayMs INTEGER NOT NULL DEFAULT 800")
            }
        }

        fun build(context: Context): CheckinDatabase =
            Room.databaseBuilder(context, CheckinDatabase::class.java, "checkin-box.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
    }
}
