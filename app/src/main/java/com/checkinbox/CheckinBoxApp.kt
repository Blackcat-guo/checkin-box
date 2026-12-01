package com.checkinbox

import android.app.Application
import com.checkinbox.data.CheckinDatabase
import com.checkinbox.data.SettingsStore

class CheckinBoxApp : Application() {
    lateinit var db: CheckinDatabase
        private set
    lateinit var settings: SettingsStore
        private set

    override fun onCreate() {
        super.onCreate()
        db = CheckinDatabase.build(this)
        settings = SettingsStore(db.settingDao())
    }
}
