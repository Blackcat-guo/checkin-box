package com.checkinbox

import android.app.Application
import com.checkinbox.backup.BackupService
import com.checkinbox.data.CheckinDatabase
import com.checkinbox.data.SettingsStore
import com.checkinbox.domain.RuleRepository
import com.checkinbox.security.CookieCipher

class CheckinBoxApp : Application() {
    lateinit var db: CheckinDatabase
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var cookieCipher: CookieCipher
        private set
    lateinit var ruleRepository: RuleRepository
        private set
    lateinit var backupService: BackupService
        private set

    override fun onCreate() {
        super.onCreate()
        db = CheckinDatabase.build(this)
        settings = SettingsStore(db.settingDao())
        cookieCipher = CookieCipher()
        ruleRepository = RuleRepository(db.siteDao())
        backupService = BackupService(db.siteDao(), db.accountDao(), cookieCipher)
    }
}
