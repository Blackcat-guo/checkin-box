package com.checkinbox.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.checkinbox.domain.ScheduleMath
import java.util.concurrent.TimeUnit

/** 定时签到的唯一调度入口：设置页只调这里，不直接碰 WorkManager。 */
object CheckinScheduler {

    const val PERIODIC_NAME = "daily_checkin"
    const val ONE_SHOT_NAME = "manual_checkin"

    private val network = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    /** 每天 hour:00 跑一次；重复调用会按新时间重排（用户改时间即时生效）。 */
    fun schedule(context: Context, hour: Int) {
        val request = PeriodicWorkRequestBuilder<CheckinWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(
                ScheduleMath.nextDelayMillis(hour, System.currentTimeMillis()),
                TimeUnit.MILLISECONDS
            )
            .setConstraints(network)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.MINUTES)
            .addTag(CheckinWorker.TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_NAME,
            ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_NAME)
    }

    /** 设置页的「现在跑一次」：不等定时，不受定时开关影响。 */
    fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<CheckinWorker>()
            .setConstraints(network)
            .setInputData(workDataOf(CheckinWorker.KEY_MANUAL to true))
            .addTag(CheckinWorker.TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            ONE_SHOT_NAME,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
