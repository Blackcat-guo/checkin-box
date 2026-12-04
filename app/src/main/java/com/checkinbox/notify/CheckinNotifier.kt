package com.checkinbox.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.checkinbox.R
import com.checkinbox.data.CheckinStatus
import com.checkinbox.diag.CrashLogger
import com.checkinbox.domain.BatchItem

/**
 * 定时签到的结果通知。
 * 只报数量与需要处理的站点，绝不把 Cookie、消息原文里的敏感内容贴进通知。
 *
 * 通知不是关键路径：任何一步失败都只留证，绝不把异常抛给调用方
 * （后台 Worker 里抛出去会被吞成 retry，用户只看到"签到没反应"）。
 */
object CheckinNotifier {

    const val CHANNEL_ID = "daily_checkin"
    const val EXTRA_SITE_ID = "com.checkinbox.extra.SITE_ID"
    private const val NOTIFICATION_ID = 2001

    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        runCatching {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "定时签到",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = "每日定时签到完成后提醒结果" }
            )
        }.onFailure { CrashLogger.event("notify", "通知渠道创建失败", it) }
    }

    fun post(context: Context, title: String, text: String, siteId: Long? = null) {
        runCatching {
            if (!canPost(context)) return
            ensureChannel(context)
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val intent = Intent(context, com.checkinbox.MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                if (siteId != null && siteId > 0L) putExtra(EXTRA_SITE_ID, siteId)
            }
            val pending = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pending)
                .build()
            manager.notify(NOTIFICATION_ID, notification)
        }.onFailure { CrashLogger.event("notify", "结果通知发送失败", it) }
    }

    /** 汇总一次批量结果：成功/已签/失败/需登录/未知分别计数，只点出需要人工处理的站名。 */
    fun finished(context: Context, items: List<BatchItem>) {
        if (items.isEmpty()) return
        val done = items.count { it.status == CheckinStatus.SUCCESS || it.status == CheckinStatus.ALREADY }
        val failed = items.count { it.status == CheckinStatus.FAILED }
        val needLogin = items.count { it.status == CheckinStatus.NEED_LOGIN }
        val unknown = items.count { it.status == CheckinStatus.UNKNOWN }
        val parts = mutableListOf<String>()
        parts += "成功 " + done + "/" + items.size
        if (failed > 0) parts += "失败 " + failed
        if (needLogin > 0) parts += "需登录 " + needLogin
        if (unknown > 0) parts += "未知 " + unknown
        val attention = items
            .filter { it.status == CheckinStatus.NEED_LOGIN || it.status == CheckinStatus.FAILED }
            .map { it.name }
            .distinct()
            .take(3)
        val text = if (attention.isEmpty()) {
            parts.joinToString(" · ")
        } else {
            parts.joinToString(" · ") + "\n需要处理：" + attention.joinToString("、")
        }
        val attentionSiteId = items.firstOrNull { it.status == CheckinStatus.NEED_LOGIN || it.status == CheckinStatus.FAILED }?.siteId
        post(context, "签到完成", text, attentionSiteId)
    }
}
