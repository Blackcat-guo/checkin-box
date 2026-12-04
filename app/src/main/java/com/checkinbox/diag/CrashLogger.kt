package com.checkinbox.diag

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import java.io.File

import com.checkinbox.domain.DiagReports
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 本机崩溃/卡死/异常落盘（调试期用）。
 *
 * 背景：这台开发机上没有 adb、android_shell 也没开，崩溃后拿不到 logcat。
 * 所以把未捕获异常、主线程卡死、以及"吞掉不该吞的异常"写到用户能看到的
 * Download/DSH-Go/ 下，便于事后定位。
 *
 * 硬约束：
 * - 只写堆栈与阶段足迹，不写 Cookie/token（这里也不会 dump 应用状态）。
 * - 写入失败绝不能引发二次崩溃：全程 runCatching。
 * - API 29+ 走 MediaStore（无需权限）；更低版本只写应用私有/外置私有目录。
 *
 * 三类产物：
 * - checkinbox-crash-*.txt  未捕获异常（真正的闪退）
 * - checkinbox-stall-*.txt  主线程阻塞超过 5 秒（表现为"卡死"，常被用户当成闪退）
 * - checkinbox-<tag>-*.txt  业务里被兜住但需要留证的异常（后台任务、WebView、Keystore）
 */
object CrashLogger {

    private const val CRASH_PREFIX = "checkinbox-crash-"
    private const val REPORT_PREFIX = "checkinbox-"
    private const val BREADCRUMB_LIMIT = 40
    private const val STALL_THRESHOLD_MS = 5_000L
    private const val WATCHDOG_POLL_MS = 1_000L
    private const val EVENT_THROTTLE_MS = 60_000L

    private val breadcrumbs = ArrayDeque<String>()
    private val breadcrumbLock = Any()
    private val installed = AtomicBoolean(false)
    private val watchdogStarted = AtomicBoolean(false)
    private val lastEventAt = HashMap<String, Long>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var lastMainThreadPing = SystemClock.uptimeMillis()

    fun install(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (installed.compareAndSet(false, true)) {
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching { writeCrash(app, thread, throwable) }
                previous?.uncaughtException(thread, throwable)
            }
        }
        startWatchdog(app)
    }

    /**
     * 记一条阶段足迹（内存里滚动保留最近 40 条）。
     * 崩溃报告会带上它，用来判断"崩在哪一步"——没有它，堆栈只能说明崩在哪个函数。
     */
    fun breadcrumb(name: String) {
        synchronized(breadcrumbLock) {
            breadcrumbs.addLast(timeStamp() + " " + name)
            while (breadcrumbs.size > BREADCRUMB_LIMIT) breadcrumbs.removeFirst()
        }
    }

    /**
     * 被代码兜住、但需要留证的异常（后台任务失败、WebView 起不来、Keystore 异常……）。
     * 同一 tag+message 在 60 秒内只落一次盘，避免定时任务刷屏。
     * 自身绝不抛异常：诊断代码出错不能影响业务。
     */
    fun event(tag: String, message: String, error: Throwable? = null) {
        val app = appContext ?: return
        runCatching {
            val key = tag + "|" + message
            val now = System.currentTimeMillis()
            val last = synchronized(lastEventAt) {
                val previous = lastEventAt[key]
                lastEventAt[key] = now
                previous
            }
            if (last != null && now - last < EVENT_THROTTLE_MS) return
            writeReport(
                context = app,
                kind = tag,
                title = message,
                detail = error?.stackTraceToString().orEmpty()
            )
        }
    }

    /** 主线程卡死看门狗：主线程被阻塞超过 5 秒就落一份报告，恢复后自动复位。 */
    private fun startWatchdog(app: Context) {
        if (!watchdogStarted.compareAndSet(false, true)) return
        runCatching {
            val handler = Handler(Looper.getMainLooper())
            val ping = object : Runnable {
                override fun run() {
                    lastMainThreadPing = SystemClock.uptimeMillis()
                    handler.postDelayed(this, WATCHDOG_POLL_MS)
                }
            }
            handler.post(ping)
            Thread({
                var reported = false
                while (true) {
                    runCatching { Thread.sleep(WATCHDOG_POLL_MS) }
                    val blockedFor = SystemClock.uptimeMillis() - lastMainThreadPing
                    if (blockedFor > STALL_THRESHOLD_MS) {
                        if (!reported) {
                            reported = true
                            runCatching {
                                writeReport(
                                    context = app,
                                    kind = "stall",
                                    title = "主线程阻塞约 " + blockedFor + "ms（可能被系统判定 ANR 并杀掉）",
                                    detail = ""
                                )
                            }
                        }
                    } else {
                        reported = false
                    }
                }
            }, "checkinbox-watchdog").apply { isDaemon = true }.start()
        }.onFailure { runCatching { writeReport(app, "diag", "看门狗启动失败", it.stackTraceToString()) } }
    }

    private fun writeCrash(context: Context, thread: Thread, throwable: Throwable) {
        val body = buildString {
            appendLine("签到盒崩溃报告")
            appendDevice(context)
            appendLine("线程：" + thread.name)
            appendLine()
            appendLine(throwable.stackTraceToString())
            appendBreadcrumbs()
        }
        writeFile(context, CRASH_PREFIX + timeStamp() + ".txt", body)
    }

    private fun writeReport(context: Context, kind: String, title: String, detail: String) {
        val safeKind = kind.lowercase(Locale.US).filter { it.isLetterOrDigit() || it == '-' }.ifBlank { "event" }
        val body = buildString {
            appendLine("签到盒诊断记录（" + safeKind + "）")
            appendDevice(context)
            appendLine("事件：" + title)
            if (detail.isNotBlank()) {
                appendLine()
                appendLine(detail)
            }
            appendBreadcrumbs()
        }
        writeFile(context, REPORT_PREFIX + safeKind + "-" + timeStamp() + ".txt", body)
    }

    private fun StringBuilder.appendDevice(context: Context) {
        appendLine("时间：" + timeStamp())
        appendLine("版本：" + context.packageName)
        appendLine(
            "设备：" + Build.MANUFACTURER + " " + Build.MODEL +
                " / Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
        )
    }

    private fun StringBuilder.appendBreadcrumbs() {
        val snapshot = synchronized(breadcrumbLock) { breadcrumbs.toList() }
        appendLine()
        appendLine("最近阶段足迹（新→旧）：")
        if (snapshot.isEmpty()) {
            appendLine("（无）")
        } else {
            snapshot.asReversed().forEach { appendLine("  " + it) }
        }
    }

    private fun writeFile(context: Context, name: String, body: String) {
        // 兜底一：应用私有/外置私有目录，至少不会被丢掉。
        runCatching {
            val dir = context.getExternalFilesDir(null) ?: context.filesDir
            File(dir, name).apply {
                parentFile?.mkdirs()
                writeText(body)
            }
        }

        // 兜底二：MediaStore，用户能在文件管理器的 Download/DSH-Go 里直接看到。
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/DSH-Go")
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching
                resolver.openOutputStream(uri)?.use { it.write(body.toByteArray()) }
            }
        }
    }

    private fun timeStamp(): String =
        SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    data class ReportEntry(
        val name: String,
        val kind: String,
        val sizeBytes: Long,
        val modifiedAt: Long,
        val summary: String,
    )

    /** 只读列举：扫描应用私有外置目录下的诊断报告，按 mtime 降序，最多 limit 条。 */
    fun recentReports(context: Context, limit: Int = 20): List<ReportEntry> {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        val files = dir.listFiles { f ->
            f.isFile && f.name.startsWith(REPORT_PREFIX) && f.name.endsWith(".txt")
        } ?: emptyArray()
        val snapshots = files.map { f ->
            DiagReports.FileSnapshot(
                name = f.name,
                sizeBytes = f.length(),
                modifiedAt = f.lastModified(),
                content = runCatching { f.readText() }.getOrDefault(""),
            )
        }
        return DiagReports.recentReports(snapshots, limit).map { e ->
            ReportEntry(e.name, e.kind, e.sizeBytes, e.modifiedAt, e.summary)
        }
    }
}
