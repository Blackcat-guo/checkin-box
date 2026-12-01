package com.checkinbox.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.checkinbox.data.CheckinLog
import com.checkinbox.data.LogDao
import com.checkinbox.data.SiteDao
import com.checkinbox.domain.DayCount
import com.checkinbox.domain.Stats
import com.checkinbox.ui.components.ConfirmDialog
import com.checkinbox.ui.components.EmptyState
import com.checkinbox.ui.components.IosDivider
import com.checkinbox.ui.components.LargeTitle
import com.checkinbox.ui.components.SectionCard
import com.checkinbox.ui.components.SectionHeader
import com.checkinbox.ui.components.StatusPill
import com.checkinbox.ui.theme.IosColors
import com.checkinbox.ui.theme.iosPalette
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 热力图覆盖最近 12 周（84 天）。 */
private const val HEATMAP_DAYS = 84
private const val CELL = 15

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

    LazyColumn(modifier.fillMaxSize().statusBarsPadding()) {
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
            item { SectionHeader("明细") }
            items(logs, key = { it.id }) { log ->
                LogCard(log, siteNames[log.siteId] ?: "已删除的站点")
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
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
