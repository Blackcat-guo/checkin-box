package com.checkinbox.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.checkinbox.CheckinBoxApp
import com.checkinbox.data.SettingsStore
import com.checkinbox.domain.BatchCheckinRunner
import com.checkinbox.domain.CheckinService
import com.checkinbox.notify.CheckinNotifier

/**
 * 后台批量签到。真正执行的是 BatchCheckinRunner（它自己切主线程建 WebView）；
 * 这里只负责读设置、挑站点、汇总通知。
 */
class CheckinWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? CheckinBoxApp ?: return Result.failure()
        val manual = inputData.getBoolean(KEY_MANUAL, false)
        if (!manual && !app.settings.getBoolean(SettingsStore.KEY_SCHEDULE_ENABLED)) {
            return Result.success()
        }
        val sites = app.db.siteDao().all().filter { it.enabled }
        if (sites.isEmpty()) return Result.success()

        return runCatching {
            val service = CheckinService(
                siteDao = app.db.siteDao(),
                accountDao = app.db.accountDao(),
                logDao = app.db.logDao(),
                cookieCipher = app.cookieCipher
            )
            val runner = BatchCheckinRunner(app, app.db.siteDao(), service)
            val items = runner.runAll { }
            CheckinNotifier.finished(app, items)
            Result.success()
        }.getOrElse {
            // 失败交给 WorkManager 退避重试；不在通知里暴露内部异常文本。
            Result.retry()
        }
    }

    companion object {
        const val KEY_MANUAL = "manual"
        const val TAG = "checkin"
    }
}
