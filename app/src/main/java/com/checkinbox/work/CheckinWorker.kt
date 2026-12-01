package com.checkinbox.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.checkinbox.CheckinBoxApp
import com.checkinbox.data.SettingsStore
import com.checkinbox.diag.CrashLogger
import com.checkinbox.domain.BatchCheckinRunner
import com.checkinbox.domain.CheckinService
import com.checkinbox.notify.CheckinNotifier
import kotlinx.coroutines.CancellationException

/**
 * 后台批量签到。真正执行的是 BatchCheckinRunner（它自己切主线程建 WebView）；
 * 这里只负责读设置、挑站点、汇总通知。
 *
 * 防御要点（闪退排查结论）：
 * - 后台任务里建 WebView 是"能崩但崩了没人看见"的典型：异常被吞成 retry 之后
 *   用户只看到"定时签到没反应"。所以每一段失败都要落一份诊断记录。
 * - CancellationException 必须原样抛出，不能当成失败去重试（WorkManager 取消语义）。
 * - Application 初始化降级（db 为空）时直接失败，不要 NPE。
 */
class CheckinWorker(appContext: Context, params: WorkerParameters) :
    CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        CrashLogger.breadcrumb("CheckinWorker.doWork 开始")
        val app = applicationContext as? CheckinBoxApp
        if (app == null) {
            CrashLogger.event("worker", "applicationContext 不是 CheckinBoxApp，无法执行后台签到")
            return Result.failure()
        }
        // CheckinBoxApp 里 db / settings 是非空 lateinit，正常路径不会为 null；
        // 但 Worker 有可能在 Application.onCreate 尚未跑完时被拉起（进程被 WorkManager 冷启），
        // 那时读取 lateinit 会抛 UninitializedPropertyAccessException —— 在后台线程抛就是崩溃。
        val db = try {
            app.db
        } catch (e: Exception) {
            CrashLogger.event("worker", "数据库未就绪（Application 初始化未完成），跳过本次后台签到", e)
            return Result.failure()
        }
        val settings = try {
            app.settings
        } catch (e: Exception) {
            CrashLogger.event("worker", "设置未就绪（Application 初始化未完成），跳过本次后台签到", e)
            return Result.failure()
        }

        val manual = inputData.getBoolean(KEY_MANUAL, false)
        if (!manual && !settings.getBoolean(SettingsStore.KEY_SCHEDULE_ENABLED)) {
            return Result.success()
        }

        val sites = try {
            db.siteDao().all().filter { it.enabled }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CrashLogger.event("worker", "读取站点失败", e)
            return Result.retry()
        }
        if (sites.isEmpty()) return Result.success()

        return try {
            val service = CheckinService(
                siteDao = db.siteDao(),
                accountDao = db.accountDao(),
                logDao = db.logDao(),
                cookieCipher = app.cookieCipher
            )
            val runner = BatchCheckinRunner(app, db.siteDao(), service)
            val items = runner.runAll { }
            CrashLogger.breadcrumb("CheckinWorker 批量结束，共 " + items.size + " 站")
            CheckinNotifier.finished(app, items)
            Result.success()
        } catch (e: CancellationException) {
            // 用户取消 / 系统回收：不是失败，交给 WorkManager 的取消语义。
            CrashLogger.breadcrumb("CheckinWorker 被取消")
            throw e
        } catch (e: Throwable) {
            // 后台建 WebView 失败（WebView 被禁用、渲染进程起不来、内存不足）都在这里。
            CrashLogger.event("worker", "后台批量签到异常，已安排重试", e)
            Result.retry()
        }
    }

    companion object {
        const val KEY_MANUAL = "manual"
        const val TAG = "checkin"
    }
}
