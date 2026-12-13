package com.checkinbox.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.checkinbox.data.Site
import com.checkinbox.data.SiteDao
import com.checkinbox.domain.BatchCheckinRunner
import com.checkinbox.domain.BatchItem
import com.checkinbox.domain.BatchProgress
import com.checkinbox.ui.components.EmptyState
import com.checkinbox.ui.components.IosDivider
import com.checkinbox.ui.components.IosIcon
import com.checkinbox.ui.components.IosRow
import com.checkinbox.ui.components.IosSwitch
import com.checkinbox.ui.components.IosTextButton
import com.checkinbox.ui.components.IosTextField
import com.checkinbox.ui.components.LargeTitle
import com.checkinbox.ui.components.SecondaryButton
import com.checkinbox.ui.components.SectionCard
import com.checkinbox.ui.components.StatusPill
import com.checkinbox.ui.theme.IosColors
import com.checkinbox.ui.theme.iosPalette
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 列表里直接标出这一站是走代理还是直连，省得进详情页才发现。 */
private fun proxySuffix(mode: Int): String = when (mode) {
    1 -> " · 走代理"
    2 -> " · 直连"
    else -> ""
}

/** 站点列表页：iOS 卡片列表 + 代理标签，全部用 iOS 自绘组件，不依赖 material3。 */
@Composable
fun SitesScreen(
    siteDao: SiteDao,
    onOpenSite: (Long) -> Unit,
    modifier: Modifier = Modifier,
    batchRunner: BatchCheckinRunner? = null,
    // 批量清单里「继续」带接力语义：进详情页后直接开浏览器等用户过验证，
    // 而不是像普通打开那样落在详情页上（那里最近结果为空，看不到接力入口）。
    onResumeSite: ((Long) -> Unit)? = null
) {
    val sites by siteDao.observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var showAdd by remember { mutableStateOf(false) }
    var batchProgress by remember { mutableStateOf<BatchProgress?>(null) }
    var batchJob by remember { mutableStateOf<Job?>(null) }
    val palette = iosPalette()

    Column(modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LargeTitle("站点", Modifier.weight(1f))
            if (batchRunner != null && sites.any { it.enabled }) {
                IosTextButton(
                    text = if (batchJob?.isActive == true) "签到中…" else "全部签到",
                    onClick = {
                        batchProgress = BatchProgress(0, sites.count { it.enabled }, null, emptyList())
                        batchJob = scope.launch {
                            val items = batchRunner.runAll { progress ->
                                batchProgress = progress
                            }
                            batchProgress = BatchProgress(items.size, sites.count { it.enabled }, null, items)
                        }
                    },
                    modifier = Modifier.padding(end = 10.dp).padding(horizontal = 8.dp, vertical = 6.dp),
                    enabled = batchJob?.isActive != true
                )
            }
            Box(
                Modifier
                    .padding(end = 20.dp)
                    .size(32.dp)
                    .background(IosColors.Blue.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                    .clickable { showAdd = true },
                contentAlignment = Alignment.Center
            ) {
                IosIcon(Icons.Rounded.Add, tint = IosColors.Blue, modifier = Modifier.size(22.dp))
            }
        }

        if (sites.isEmpty()) {
            EmptyState(
                title = "还没有站点",
                hint = "点右上角 ＋ 添加一个要签到的网站",
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                item {
                    SectionCard {
                        sites.forEachIndexed { index, site ->
                            IosRow(
                                title = site.name,
                                subtitle = site.url + proxySuffix(site.proxyMode),
                                leading = {
                                    IosIcon(Icons.Rounded.CheckCircle, tint = IosColors.Blue, modifier = Modifier.size(22.dp))
                                },
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        StatusPill(site.lastStatus)
                                        Spacer(Modifier.width(8.dp))
                                        IosSwitch(site.enabled, onCheckedChange = { enabled ->
                                            scope.launch { siteDao.update(site.copy(enabled = enabled)) }
                                        })
                                    }
                                },
                                onClick = { onOpenSite(site.id) }
                            )
                            if (index != sites.lastIndex) IosDivider()
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }

        batchProgress?.let { progress ->
            BatchDialog(
                progress = progress,
                running = batchJob?.isActive == true,
                onCancel = { batchJob?.cancel(); batchJob = null },
                onDismiss = {
                    batchJob?.cancel()
                    batchJob = null
                    batchProgress = null
                },
                onResume = { onResumeSite?.invoke(it) ?: onOpenSite(it) }
            )
        }

        if (showAdd) {
            AddSiteDialog(
                onDismiss = { showAdd = false },
                onConfirm = { name, url ->
                    scope.launch {
                        siteDao.insert(Site(name = name, url = url))
                        showAdd = false
                    }
                }
            )
        }
    }
}

/** 批量签到的进度面板：边跑边出结果，可中途停止。 */
@Composable
private fun BatchDialog(
    progress: BatchProgress,
    running: Boolean,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onResume: (Long) -> Unit
) {
    val palette = iosPalette()
    Dialog(onDismissRequest = { if (!running) onDismiss() }) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(palette.card, RoundedCornerShape(16.dp))
                .padding(20.dp)
        ) {
            Text(
                if (running) "正在签到" else "签到完成",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = palette.text
            )
            Spacer(Modifier.height(4.dp))
            Text(
                progress.done.toString() + " / " + progress.total +
                    (progress.current?.let { " · " + it } ?: ""),
                fontSize = 13.sp,
                color = palette.secondary
            )
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                progress.items.forEach { item ->
                    // 批量还在跑时「继续」置灰：点进去会离开本页，正在跑的批次会被连带取消。
                    BatchRow(item, onResume, resumeEnabled = !running)
                    IosDivider()
                }
                if (progress.items.isEmpty()) {
                    Text("等待第一个站点返回…", fontSize = 13.sp, color = palette.secondary)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                if (running) {
                    IosTextButton(text = "停止", onClick = onCancel)
                } else {
                    IosTextButton(text = "完成", onClick = onDismiss)
                }
            }
        }
    }
}

@Composable
private fun BatchRow(item: BatchItem, onResume: (Long) -> Unit, resumeEnabled: Boolean) {
    val palette = iosPalette()
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(item.name, fontSize = 15.sp, color = palette.text, modifier = Modifier.weight(1f))
        StatusPill(item.status)
        if (item.canResume) {
            IosTextButton(text = "继续", onClick = { onResume(item.siteId) }, enabled = resumeEnabled)
        }
    }
}

@Composable
private fun AddSiteDialog(onDismiss: () -> Unit, onConfirm: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val valid = name.isNotBlank() && (url.startsWith("https://") || url.startsWith("http://"))
    val palette = iosPalette()

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(palette.card, RoundedCornerShape(16.dp))
                .padding(20.dp)
        ) {
            Text("添加站点", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = palette.text)
            Spacer(Modifier.height(14.dp))
            IosTextField(value = name, onValueChange = { name = it }, label = "名称")
            Spacer(Modifier.height(10.dp))
            IosTextField(value = url, onValueChange = { url = it }, label = "网址（含 https://）")
            Spacer(Modifier.height(6.dp))
            Text("保存后可在详情里录制或手写签到规则", fontSize = 12.sp, color = palette.secondary)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IosTextButton(text = "取消", onClick = onDismiss)
                IosTextButton(text = "添加", enabled = valid, onClick = { onConfirm(name.trim(), url.trim()) })
            }
        }
    }
}

