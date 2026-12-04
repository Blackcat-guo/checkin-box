package com.checkinbox.ui.screens

import android.app.NotificationManager
import android.content.Context
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.checkinbox.data.SettingsStore
import com.checkinbox.diag.CrashLogger
import com.checkinbox.domain.SelfCheck
import com.checkinbox.domain.SelfCheckItem
import com.checkinbox.security.KeystoreKeys
import com.checkinbox.ui.components.ConfirmDialog
import com.checkinbox.ui.components.EmptyState
import com.checkinbox.ui.components.IosDivider
import com.checkinbox.ui.components.IosRow
import com.checkinbox.ui.components.IosTextButton
import com.checkinbox.ui.components.LargeTitle
import com.checkinbox.ui.components.SectionCard
import com.checkinbox.ui.components.SectionHeader
import com.checkinbox.ui.theme.IosColors
import com.checkinbox.ui.theme.iosPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 稳定性自检：只在本机读状态与诊断文件，不上传任何内容。
 * 目标是让用户（和接手的人）一眼看出「哪一环坏了」，而不是去猜。
 */
@Composable
fun SelfCheckScreen(
    settings: SettingsStore,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }
    val palette = iosPalette()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    val scheduleEnabled by settings.observeBoolean(SettingsStore.KEY_SCHEDULE_ENABLED)
        .collectAsStateWithLifecycle(initialValue = false)
    val versionName = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "未知" }

    var items by remember { mutableStateOf<List<SelfCheckItem>>(emptyList()) }
    var reports by remember { mutableStateOf<List<CrashLogger.ReportEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshTick by remember { mutableStateOf(0) }
    var openedReport by remember { mutableStateOf<CrashLogger.ReportEntry?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(refreshTick, scheduleEnabled) {
        loading = true
        val facts = withContext(Dispatchers.IO) {
            val keystoreReady = runCatching { KeystoreKeys.secretKey(KeystoreKeys.ALIAS_COOKIE) }.isSuccess
            val webViewAvailable = runCatching { WebView.getCurrentWebViewPackage() }.getOrNull() != null
            val notificationAllowed = runCatching {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).areNotificationsEnabled()
            }.getOrDefault(false)
            val allReports = runCatching { CrashLogger.recentReports(context, 50) }.getOrDefault(emptyList())
            Triple(keystoreReady, webViewAvailable, notificationAllowed) to allReports
        }
        val (checks, allReports) = facts
        items = SelfCheck.evaluate(
            SelfCheck.Facts(
                keystoreReady = checks.first,
                webViewAvailable = checks.second,
                notificationAllowed = checks.third,
                scheduleEnabled = scheduleEnabled,
                reportCount = allReports.size,
                versionName = versionName,
                crashCount = allReports.count { it.kind == "crash" }
            )
        )
        reports = allReports
        loading = false
    }

    val timeFormat = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    Column(
        modifier
            .fillMaxSize()
            .background(palette.background)
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IosTextButton(text = "‹ 设置", onClick = onBack)
            Spacer(Modifier.weight(1f))
            IosTextButton(text = "重新检查", onClick = { refreshTick++ })
        }
        LargeTitle("稳定性自检")

        SectionHeader("检查结果")
        SectionCard {
            items.forEachIndexed { index, item ->
                if (index > 0) IosDivider()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.title, fontSize = 16.sp, color = palette.text, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(3.dp))
                        Text(item.detail, fontSize = 13.sp, color = palette.secondary, lineHeight = 18.sp)
                    }
                    Spacer(Modifier.width(10.dp))
                    SelfCheckPill(item.status)
                }
            }
            if (loading) {
                IosDivider()
                Text(
                    "正在检查…",
                    Modifier.fillMaxWidth().padding(16.dp),
                    fontSize = 13.sp,
                    color = palette.secondary
                )
            }
        }

        SectionHeader("最近诊断记录")
        if (reports.isEmpty()) {
            SectionCard {
                EmptyState(title = "还没有诊断记录", hint = "出现崩溃或卡顿时，这里会自动留下记录。")
            }
        } else {
            SectionCard {
                reports.forEachIndexed { index, report ->
                    if (index > 0) IosDivider()
                    IosRow(
                        title = report.name,
                        subtitle = timeFormat.format(Date(report.modifiedAt)) + " · " + report.kind + " · " + humanSize(report.sizeBytes) + "\n" + report.summary,
                        onClick = { openedReport = report }
                    )
                }
            }
        }

        Text(
            "诊断记录只含时间、页面与错误摘要，不含 Cookie 与口令。长按可复制内容反馈给开发者。",
            Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            fontSize = 12.sp,
            color = palette.secondary,
            lineHeight = 17.sp
        )
        Spacer(Modifier.height(28.dp))
    }

    openedReport?.let { report ->
        ConfirmDialog(
            title = report.name,
            message = report.summary,
            confirmText = "复制内容",
            onDismiss = { openedReport = null },
            onConfirm = {
                clipboard.setText(AnnotatedString(report.name + "\n" + report.summary))
                openedReport = null
                notice = "已复制到剪贴板"
            }
        )
    }

    notice?.let { message ->
        ConfirmDialog(
            title = "提示",
            message = message,
            confirmText = "好",
            onDismiss = { notice = null },
            onConfirm = { notice = null }
        )
    }
}

@Composable
private fun SelfCheckPill(status: SelfCheckItem.Status) {
    val (label, color) = when (status) {
        SelfCheckItem.Status.OK -> "正常" to IosColors.Green
        SelfCheckItem.Status.WARN -> "注意" to IosColors.Orange
        SelfCheckItem.Status.FAIL -> "异常" to IosColors.Red
    }
    Text(
        text = label,
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium
    )
}

private fun humanSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1fMB", bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> (bytes / 1024) .toString() + "KB"
    else -> bytes.toString() + "B"
}
