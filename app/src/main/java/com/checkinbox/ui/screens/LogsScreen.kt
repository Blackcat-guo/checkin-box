package com.checkinbox.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.checkinbox.data.LogDao
import com.checkinbox.data.SiteDao
import com.checkinbox.data.CheckinLog
import com.checkinbox.ui.components.EmptyState
import com.checkinbox.ui.components.IosDivider
import com.checkinbox.ui.components.LargeTitle
import com.checkinbox.ui.components.SectionCard
import com.checkinbox.ui.components.SectionHeader
import com.checkinbox.ui.components.StatusPill
import com.checkinbox.ui.theme.iosPalette
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun LogsScreen(logDao: LogDao, siteDao: SiteDao, modifier: Modifier = Modifier) {
    val logs by logDao.observeRecent().collectAsStateWithLifecycle(initialValue = emptyList())
    val sites by siteDao.observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val siteNames = sites.associate { it.id to it.name }
    val palette = iosPalette()

    Column(modifier.fillMaxSize().statusBarsPadding()) {
        LargeTitle("记录")
        if (logs.isEmpty()) {
            EmptyState(
                title = "还没有签到记录",
                hint = "手动或定时签到后，结果会出现在这里",
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn {
                item { SectionHeader("最近 " + logs.size + " 条") }
                items(logs, key = { it.id }) { log ->
                    LogCard(log, siteNames[log.siteId] ?: "已删除的站点", palette.secondary)
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun LogCard(log: CheckinLog, siteName: String, secondaryColor: androidx.compose.ui.graphics.Color) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(siteName, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = iosPalette().text)
                Spacer(Modifier.width(8.dp))
                StatusPill(log.status)
                Spacer(Modifier.weight(1f))
                Text(formatTime(log.ts), fontSize = 12.sp, color = secondaryColor)
            }
            if (log.message.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(log.message, fontSize = 13.sp, color = secondaryColor, maxLines = 3)
            }
        }
        IosDivider()
    }
}

private val timeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())

private fun formatTime(ts: Long): String = timeFormatter.format(Instant.ofEpochMilli(ts))
