package com.checkinbox

import android.app.Application
import android.os.Looper
import androidx.room.Room
import com.checkinbox.backup.BackupService
import com.checkinbox.data.CheckinDatabase
import com.checkinbox.data.SettingsStore
import com.checkinbox.diag.CrashLogger
import com.checkinbox.domain.RuleRepository
import com.checkinbox.security.CookieCipher

/**
 * Application 里的任何一次同步初始化抛异常，都是"一启动就闪退"。
 * 所以：崩溃兜底先装、每一步留足迹、能降级的不许抛。
 *
 * 字段类型保持非空（MainActivity / 各 Screen 直接按非空使用）：
 * - [cookieCipher] 有内存密钥兜底，永不抛。
 * - [db] 打开失败时退回内存数据库：站点数据会空，但 App 能起来，用户能看到提示而不是闪退。
 */
class CheckinBoxApp : Application() {

    lateinit var db: CheckinDatabase
        private set
    lateinit var settings: SettingsStore
        private set

    /** 永远非空：Keystore 不可用时回落到内存密钥（见 CookieCipher.create）。 */
    var cookieCipher: CookieCipher = CookieCipher.create()
        private set

    lateinit var ruleRepository: RuleRepository
        private set
    lateinit var backupService: BackupService
        private set

    /** 启动降级说明（非空 = 本次运行有功能不可用，例如数据库退回了内存库）。 */
    var startupWarning: String? = null
        private set

    override fun onCreate() {
        super.onCreate()
        // 崩溃兜底必须最先装：后面任何一步崩了都要有堆栈。
        CrashLogger.install(this)
        CrashLogger.breadcrumb("Application.onCreate 开始")

        if (Looper.myLooper() != Looper.getMainLooper()) {
            // 正常不会发生；真发生了说明有代码在后台线程碰了 Application。
            CrashLogger.event("startup", "Application.onCreate 不在主线程")
        }

        val database = openDatabase()
        db = database
        settings = SettingsStore(database.settingDao())
        ruleRepository = RuleRepository(database.siteDao())

        // Keystore 失败不许抛：create() 内部已按 主 alias → 备用 alias → 内存密钥 回落。
        cookieCipher = CookieCipher.create()
        if (!cookieCipher.persistent) {
            startupWarning = "系统密钥库不可用，本次运行的 Cookie 只保存在内存里，重启后需要重新登录"
            CrashLogger.event("startup", "Keystore 不可用，使用临时密钥")
        }
        CrashLogger.breadcrumb("CookieCipher 完成 persistent=" + cookieCipher.persistent)

        backupService = BackupService(database.siteDao(), database.accountDao(), cookieCipher)
        CrashLogger.breadcrumb("Application.onCreate 结束")
    }

    /**
     * 打开磁盘数据库；失败退回内存数据库。
     * 内存库只保证"不闪退"，数据不落盘——所以必须留证并写进 [startupWarning]。
     */
    private fun openDatabase(): CheckinDatabase {
        runCatching { CheckinDatabase.build(this) }
            .onSuccess {
                CrashLogger.breadcrumb("Room 打开完成")
                return it
            }
            .onFailure { CrashLogger.event("startup", "Room 磁盘数据库打开失败，退回内存数据库", it) }

        val memory = Room.inMemoryDatabaseBuilder(this, CheckinDatabase::class.java).build()
        startupWarning = "本地数据库无法打开，本次运行的站点与记录是临时的"
        CrashLogger.breadcrumb("Room 退回内存数据库")
        return memory
    }
}
