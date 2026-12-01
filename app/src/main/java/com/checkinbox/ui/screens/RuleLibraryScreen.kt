package com.checkinbox.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.checkinbox.data.Site
import com.checkinbox.data.SiteDao
import com.checkinbox.data.LogDao
import com.checkinbox.data.SiteStats
import com.checkinbox.domain.RuleBundle
import com.checkinbox.domain.RuleRepository
import com.checkinbox.engine.Rule
import com.checkinbox.engine.RuleValidation
import com.checkinbox.engine.RuleValidator
import com.checkinbox.ui.components.EmptyState
import com.checkinbox.ui.components.IosDivider
import com.checkinbox.ui.components.IosRow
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
 * 规则库（DESIGN §6）：列出每个站点的规则来源与命中次数，可编辑、复制、导出、删除、导入。
 * 内置/导入的规则同样可复制；"可用/不可用"只看 RuleValidator 的结论，不猜。
 */
@Composable
fun RuleLibraryScreen(
    siteDao: SiteDao,
    logDao: LogDao,
    ruleRepository: RuleRepository,
    onOpenEditor: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val palette = iosPalette()

    val sites by siteDao.observeAll().collectAsStateWithLifecycle(initialValue = emptyList())
    val stats by logDao.observeSiteStats().collectAsStateWithLifecycle(initialValue = emptyList())
    val statsBySite = stats.associateBy { it.siteId }

    var showImport by remember { mutableStateOf(false) }
    var actionSite by remember { mutableStateOf<Site?>(null) }
    var pendingDelete by remember { mutableStateOf<Site?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var pendingImportRules by remember { mutableStateOf<List<Rule>>(emptyList()) }

    fun applyRules(rules: List<Rule>) {
        scope.launch {
            var applied = 0
            var created = 0
            rules.forEach { rule ->
                val domain = RuleBundle.primaryDomain(rule)
                val existing = siteDao.all().firstOrNull { site ->
                    rule.match.any { it.trim().equals(hostOfSite(site.url), ignoreCase = true) }
                }
                val site = existing ?: Site(
                    name = domain.removePrefix("www.").ifBlank { "导入的站点" },
                    url = "https://" + domain
                )
                if (existing == null) {
                    val id = siteDao.insert(site)
                    created += 1
                    val createdSite = site.copy(id = id)
                    if (RuleValidator.validate(rule) is RuleValidation.Ok) {
                        ruleRepository.save(createdSite, rule)
                    }
                } else if (RuleValidator.validate(rule) is RuleValidation.Ok) {
                    ruleRepository.save(existing, rule)
                }
                applied += 1
            }
            notice = "已应用 " + applied + " 条规则" + if (created > 0) "，新建 " + created + " 个站点" else ""
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val rules = siteDao.all().mapNotNull { site -> readRule(site) }
            val text = RuleBundle.encode(rules)
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                }.isSuccess
            }
            notice = if (ok) "已导出 " + rules.size + " 条规则" else "导出失败：无法写入所选文件"
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
            }
            if (text == null) {
                notice = "导入失败：读不到文件内容"
                return@launch
            }
            val decoded = RuleBundle.decode(text)
            if (decoded.rules.isEmpty()) {
                notice = "没有可导入的规则：" + decoded.errors.firstOrNull().orEmpty()
                return@launch
            }
            pendingImportRules = decoded.rules
            notice = "读到 " + decoded.rules.size + " 条规则" +
                if (decoded.errors.isNotEmpty()) "（" + decoded.errors.size + " 条被拒绝）" else ""
        }
    }

    Column(modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .padding(start = 8.dp)
                    .size(40.dp)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Text("返回", fontSize = 15.sp, color = IosColors.Blue)
            }
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .padding(end = 12.dp)
                    .size(32.dp)
                    .background(IosColors.Blue.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                    .clickable { showImport = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "粘贴导入规则", tint = IosColors.Blue)
            }
        }
        LargeTitle("规则库")

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SectionHeader("概览")
            SectionCard {
                IosRow(
                    title = "已建规则",
                    subtitle = "其余站点签到走启发式（自动找入口）",
                    trailing = {
                        Text(
                            sites.count { readRule(it) != null }.toString() + " / " + sites.size,
                            fontSize = 17.sp,
                            color = palette.secondary
                        )
                    }
                )
            }

            if (sites.isEmpty()) {
                EmptyState(
                    title = "还没有站点",
                    hint = "先在站点页添加网站，再回来建规则",
                    modifier = Modifier.padding(top = 24.dp)
                )
            } else {
                SectionHeader("站点")
                SectionCard {
                    sites.forEachIndexed { index, site ->
                        val rule = readRule(site)
                        val stat = statsBySite[site.id]
                        IosRow(
                            title = site.name,
                            subtitle = subtitleOf(site, rule, stat),
                            trailing = {
                                Box(
                                    Modifier
                                        .size(30.dp)
                                        .clickable { actionSite = site },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("⋯", fontSize = 22.sp, color = palette.secondary)
                                }
                            },
                            onClick = { onOpenEditor(site.id) }
                        )
                        if (index != sites.lastIndex) IosDivider()
                    }
                }
            }

            SectionHeader("整包")
            SectionCard {
                IosRow(
                    title = "导出全部规则",
                    subtitle = "写成 .json 文件，可再导入或分享给别人",
                    onClick = {
                        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                        exportLauncher.launch("checkinbox-rules-$stamp.json")
                    }
                )
                IosDivider()
                IosRow(
                    title = "从文件导入",
                    subtitle = "按域名匹配已有站点；匹配不到就新建站点",
                    onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                )
            }
            Spacer(Modifier.height(28.dp))
        }
    }

    actionSite?.let { site ->
        val rule = readRule(site)
        ActionSheet(
            title = site.name,
            items = buildList<Pair<String, () -> Unit>> {
                add("编辑规则" to {
                    actionSite = null
                    onOpenEditor(site.id)
                })
                if (rule != null) {
                    add("复制规则 JSON" to {
                        clipboard.setText(AnnotatedString(RuleBundle.encodeOne(rule)))
                        actionSite = null
                        notice = "已复制到剪贴板"
                    })
                    add("删除规则" to {
                        actionSite = null
                        pendingDelete = site
                    })
                }
            },
            onDismiss = { actionSite = null }
        )
    }

    pendingDelete?.let { site ->
        ConfirmDialog(
            title = "删除规则",
            message = "删除后「" + site.name + "」会回到启发式签到。站点与登录态不受影响。",
            confirmText = "删除",
            onDismiss = { pendingDelete = null },
            onConfirm = {
                scope.launch {
                    ruleRepository.clear(site)
                    pendingDelete = null
                    notice = "已删除规则"
                }
            }
        )
    }

    if (showImport) {
        PasteImportDialog(
            onDismiss = { showImport = false },
            onConfirm = { raw ->
                showImport = false
                val decoded = RuleBundle.decode(raw)
                if (decoded.rules.isEmpty()) {
                    notice = "导入失败：" + decoded.errors.firstOrNull().orEmpty()
                } else {
                    applyRules(decoded.rules)
                }
            }
        )
    }

    if (pendingImportRules.isNotEmpty()) {
        ConfirmDialog(
            title = "应用导入的规则",
            message = "将按域名匹配站点并覆盖同名站点的规则；匹配不到的会新建站点。共 " +
                pendingImportRules.size + " 条。",
            confirmText = "应用",
            onDismiss = { pendingImportRules = emptyList() },
            onConfirm = {
                val rules = pendingImportRules
                pendingImportRules = emptyList()
                applyRules(rules)
            }
        )
    }

    notice?.let { text ->
        NoticeDialog(text = text, onDismiss = { notice = null })
    }
}

private fun readRule(site: Site): Rule? {
    val raw = site.ruleJson ?: return null
    return (RuleValidator.validate(raw) as? RuleValidation.Ok)?.rule
}

private fun sourceLabel(source: String): String = when (source) {
    Rule.SOURCE_BUILTIN -> "内置"
    Rule.SOURCE_RECORDED -> "录制"
    Rule.SOURCE_MANUAL -> "手写"
    Rule.SOURCE_IMPORTED -> "导入"
    else -> source
}

private fun subtitleOf(site: Site, rule: Rule?, stat: SiteStats?): String {
    val hit = if (stat == null) "" else " · 命中 " + stat.done + "/" + stat.total
    return if (rule == null) {
        hostOfSite(site.url) + " · 启发式" + hit
    } else {
        sourceLabel(rule.source) + " · " + rule.match.joinToString(", ") + " · " + rule.actions.size + " 步" + hit
    }
}

private fun hostOfSite(url: String): String = runCatching {
    java.net.URI(url.trim()).host?.removePrefix("www.")
}.getOrNull() ?: url.removePrefix("https://").removePrefix("http://").substringBefore("/")

@Composable
private fun ActionSheet(
    title: String,
    items: List<Pair<String, () -> Unit>>,
    onDismiss: () -> Unit
) {
    val palette = iosPalette()
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(palette.card, RoundedCornerShape(16.dp))
        ) {
            Text(
                title,
                Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                fontSize = 13.sp,
                color = palette.secondary
            )
            IosDivider()
            items.forEach { (label, action) ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clickable { action() }
                        .padding(vertical = 15.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, fontSize = 17.sp, color = IosColors.Blue)
                }
                IosDivider()
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onDismiss)
                    .padding(vertical = 15.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("取消", fontSize = 17.sp, fontWeight = FontWeight.Medium, color = palette.secondary)
            }
        }
    }
}

@Composable
private fun PasteImportDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val palette = iosPalette()
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(palette.card, RoundedCornerShape(16.dp))
                .padding(20.dp)
        ) {
            Text("粘贴规则 JSON", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
            Spacer(Modifier.height(6.dp))
            Text(
                "支持单条规则，也支持 {\"rules\":[…]} 整包。含 cookie/token 的规则会被拒绝。",
                fontSize = 12.sp,
                color = palette.secondary
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 220.dp),
                placeholder = { Text("{\"id\":\"my-rule\",\"match\":[\"example.com\"],…}") },
                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp)
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消", color = IosColors.Blue) }
                TextButton(enabled = text.isNotBlank(), onClick = { onConfirm(text) }) {
                    Text("导入", color = if (text.isNotBlank()) IosColors.Blue else IosColors.Gray)
                }
            }
        }
    }
}

@Composable
private fun NoticeDialog(text: String, onDismiss: () -> Unit) {
    val palette = iosPalette()
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(palette.card, RoundedCornerShape(16.dp))
                .padding(20.dp)
        ) {
            Text("提示", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
            Spacer(Modifier.height(8.dp))
            Text(text, fontSize = 14.sp, color = palette.secondary)
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier.fillMaxWidth().clickable(onClick = onDismiss).padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("好", fontSize = 17.sp, color = IosColors.Blue)
            }
        }
    }
}