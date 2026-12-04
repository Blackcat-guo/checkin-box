package com.checkinbox.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.checkinbox.data.CheckinLog
import com.checkinbox.data.LogDao
import com.checkinbox.data.SiteDao
import com.checkinbox.domain.DayCount
import com.checkinbox.domain.LogQuery
import com.checkinbox.domain.Stats
import com.checkinbox.ui.components.ConfirmDialog
import com.checkinbox.ui.components.EmptyState
import com.checkinbox.ui.components.IosDivider
import com.checkinbox.ui.components.IosTextButton
import com.checkinbox.ui.components.LargeTitle
import com.checkinbox.ui.components.SectionCard
import com.checkinbox.ui.components.SectionHeader
import com.checkinbox.ui.components.StatusPill
import com.checkinbox.ui.theme.IosColors
import com.checkinbox.ui.theme.iosPalette
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 热力图覆盖最近 12 周（84 天）。 */
private const val HEATMAP_DAYS = 84
private const val CELL = 15

/** 明细筛选胶囊的顺序；与 LogQuery.filterForLabel 一一对应。 */
private val FILTER_LABELS = listOf("全部", "成功", "已签", "失败", "需登录", "未知", "跳过")

@Composable
fun LogsScreen(logDao: LogDao, siteDao: SiteDao, modifier: Modifier = Modifier) {
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val since = remember(today) {
        today.minusDays((HEATMAP_DAYS - 1).toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
    }
    val logs by logDao.observeSince(since).collectAsStateWithLifecycle(initialValue = emptyList())
    val sites by siteDao.observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val siteNames = sites.associate { it.id to it.name }
    val palette = iosPalette()

    val days = remember(logs, today) { Stats.daily(logs, zone, today.toEpochDay(), HEATMAP_DAYS) }
    val streak = remember(logs, today) { Stats.streakDays(logs, zone, today.toEpochDay()) }
    val todayDone = remember(logs, today) { Stats.todayDoneSites(logs, zone, today.toEpochDay()) }

    // 筛选与导出：只影响「明细」列表，热力图与统计始终基于全部记录。
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var filterLabel by rememberSaveable { mutableStateOf("全部") }
    var siteFilterId by rememberSaveable { mutableStateOf(-1L) }
    val filterStatus = remember(filterLabel) { LogQuery.filterForLabel(filterLabel) }
    LaunchedEffect(sites, siteFilterId) {
        if (siteFilterId != -1L && sites.none { it.id == siteFilterId }) siteFilterId = -1L
    }
    val filteredLogs = remember(logs, filterStatus, siteFilterId) {
        logs.filter {
            LogQuery.statusMatches(it.status, filterStatus) && LogQuery.siteMatches(it.siteId, siteFilterId.takeIf { id -> id != -1L })
        }
    }
    val groupedLogs = remember(filteredLogs, zone) { LogQuery.groupByDay(filteredLogs, zone) }
    var notice by remember { mutableStateOf("") }
    var noticeOk by remember { mutableStateOf(true) }
    var confirmClear by remember { mutableStateOf(false) }
    var pendingCsv by remember { mutableStateOf("") }
    var exportedCount by remember { mutableStateOf(0) }
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            val payload = pendingCsv
            val written = runCatching {
                val out = requireNotNull(context.contentResolver.openOutputStream(uri))
                out.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            }.isSuccess
            notice = if (written) "已导出 " + exportedCount + " 条记录" else "导出失败，请重试"
            noticeOk = written
        }
        pendingCsv = ""
    }

    Box(modifier.fillMaxSize().statusBarsPadding()) {
    LazyColumn(Modifier.fillMaxSize()) {
        item { LargeTitle("记录") }

        item {
            SectionHeader("最近 " + HEATMAP_DAYS + " 天")
            SectionCard {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row {
                        Metric("今日签到", todayDone.toString() + " / " + sites.count { it.enabled }, Modifier.weight(1f))
                        Metric("连续天数", streak.toString() + " 天", Modifier.weight(1f))
                        Metric("累计记录", logs.size.toString(), Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(14.dp))
                    Heatmap(days)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("少", fontSize = 11.sp, color = palette.secondary)
                        (0..4).forEach { level ->
                            Box(
                                Modifier
                                    .padding(horizontal = 2.dp)
                                    .size(11.dp)
                                    .background(levelColor(level, palette.separator.copy(alpha = 0.35f)), RoundedCornerShape(2.5.dp))
                            )
                        }
                        Text("多", fontSize = 11.sp, color = palette.secondary)
                        Spacer(Modifier.weight(1f))
                        Text("今天 " + today.monthValue + "/" + today.dayOfMonth, fontSize = 11.sp, color = palette.secondary)
                    }
                }
            }
        }

        if (logs.isEmpty()) {
            item {
                EmptyState(
                    title = "还没有签到记录",
                    hint = "手动或定时签到后，结果会出现在这里",
                    modifier = Modifier.padding(top = 40.dp)
                )
            }
        } else {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FILTER_LABELS.forEach { label ->
                            FilterPill(
                                text = label,
                                selected = label == filterLabel,
                                onClick = { filterLabel = label }
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    IosTextButton(
                        text = "导出 CSV",
                        onClick = {
                            exportedCount = filteredLogs.size
                            pendingCsv = LogQuery.toCsv(filteredLogs, siteNames) { ts -> formatTime(ts) }
                            exportLauncher.launch(
                                "checkinbox-logs-" + LocalDate.now(zone).toString() + ".csv"
                            )
                        }
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 20.dp, top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterPill(
                        text = "全部站点",
                        selected = siteFilterId == -1L,
                        onClick = { siteFilterId = -1L }
                    )
                    sites.forEach { site ->
                        FilterPill(
                            text = site.name,
                            selected = siteFilterId == site.id,
                            onClick = { siteFilterId = site.id }
                        )
                    }
                }
            }
            if (notice.isNotBlank()) {
                item {
                    Text(
                        notice,
                        fontSize = 12.sp,
                        color = if (noticeOk) IosColors.Green else IosColors.Red,
                        modifier = Modifier.padding(start = 20.dp, top = 6.dp)
                    )
                }
            }
            item { SectionHeader("明细 · " + filteredLogs.size + " 条") }
            if (filteredLogs.isEmpty()) {
                item {
                    EmptyState(
                        title = "没有「" + filterLabel + "」的记录",
                        hint = "切换到「全部」看看",
                        modifier = Modifier.padding(top = 24.dp)
                    )
                }
            } else {
                groupedLogs.forEach { (day, dayLogs) ->
                    item(key = "day-" + day) { SectionHeader(day) }
                    items(dayLogs, key = { it.id }) { log ->
                        LogCard(log, siteNames[log.siteId] ?: "已删除的站点")
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, top = 12.dp)) {
                    IosTextButton(
                        text = "清空记录",
                        onClick = { confirmClear = true }
                    )
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    if (confirmClear) {
        ConfirmDialog(
            title = "清空签到记录",
            message = "将删除全部历史记录，热力图与统计也会一并清空。此操作不可撤销。",
            confirmText = "清空",
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                scope.launch {
                    val removed = logDao.clearAll()
                    notice = "已清空 " + removed + " 条记录"
                    noticeOk = true
                }
            }
        )
    }
    }
}

/** iOS 风格分段胶囊：选中蓝底白字，无 Material 波纹。 */
@Composable
private fun FilterPill(text: String, selected: Boolean, onClick: () -> Unit) {
    val palette = iosPalette()
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) IosColors.Blue else palette.card)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) Color.White else palette.text
        )
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = iosPalette()
    Column(modifier) {
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
        Text(label, fontSize = 12.sp, color = palette.secondary)
    }
}

/** 12 列 × 7 行（列=周，行=周一…周日）。塞不满的第一行留空。 */
@Composable
private fun Heatmap(days: List<DayCount>) {
    if (days.isEmpty()) return
    val emptyCell = iosPalette().separator.copy(alpha = 0.35f)
    val firstDay = LocalDate.ofEpochDay(days.first().epochDay)
    // 周一 = 0；把首列之前的空白补上，保证行对齐。
    val lead = (firstDay.dayOfWeek.value - 1)
    val cells: List<DayCount?> = List(lead) { null } + days
    val weeks = (cells.size + 6) / 7

    Row {
        Column {
            // 行标签只在周一/四标一下，和 GitHub 一致的信息密度。
            listOf("一", "", "", "四", "", "", "").forEach { label ->
                Box(Modifier.height((CELL + 3).dp), contentAlignment = Alignment.Center) {
                    Text(label, fontSize = 9.sp, color = iosPalette().secondary)
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        Row {
            repeat(weeks) { week ->
                Column {
                    repeat(7) { row ->
                        val cell = cells.getOrNull(week * 7 + row)
                        val level = cell?.let { Stats.level(it.done) } ?: -1
                        Box(
                            Modifier
                                .padding(1.5.dp)
                                .size(CELL.dp)
                                .background(
                                    if (level < 0) Color.Transparent else levelColor(level, emptyCell),
                                    RoundedCornerShape(3.dp)
                                )
                        )
                    }
                }
            }
        }
    }
}

private fun levelColor(level: Int, empty: Color): Color = when (level) {
    1 -> IosColors.Green.copy(alpha = 0.28f)
    2 -> IosColors.Green.copy(alpha = 0.52f)
    3 -> IosColors.Green.copy(alpha = 0.76f)
    4 -> IosColors.Green
    else -> empty
}

@Composable
private fun LogCard(log: CheckinLog, siteName: String) {
    val palette = iosPalette()
    Column(Modifier.padding(horizontal = 16.dp)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(siteName, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = palette.text)
                Spacer(Modifier.width(8.dp))
                StatusPill(log.status)
                Spacer(Modifier.weight(1f))
                Text(formatTime(log.ts), fontSize = 12.sp, color = palette.secondary)
            }
            if (log.message.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(log.message, fontSize = 13.sp, color = palette.secondary, maxLines = 3)
            }
        }
        IosDivider()
    }
}

private val timeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())

private fun formatTime(ts: Long): String = timeFormatter.format(Instant.ofEpochMilli(ts))
