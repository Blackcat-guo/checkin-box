package com.checkinbox.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.checkinbox.data.Account
import com.checkinbox.data.AccountDao
import com.checkinbox.data.CheckinLog
import com.checkinbox.data.CheckinStatus
import com.checkinbox.data.LogDao
import com.checkinbox.data.Site
import com.checkinbox.data.SiteDao
import com.checkinbox.domain.CheckinService
import com.checkinbox.domain.RuleRepository
import com.checkinbox.engine.CheckinResult
import com.checkinbox.engine.Rule
import com.checkinbox.security.CookieCipher
import com.checkinbox.ui.components.IosDivider
import com.checkinbox.ui.components.IosRow
import com.checkinbox.ui.components.SectionCard
import com.checkinbox.ui.components.SectionHeader
import com.checkinbox.ui.components.StatusPill
import com.checkinbox.ui.theme.IosColors
import com.checkinbox.ui.theme.iosPalette
import com.checkinbox.webview.BrowserController
import com.checkinbox.webview.CookieCodec
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 站点详情：一个站点从"登录"到"签到"再到"看记录"的全部入口都在这页。
 * 页面自身不实现签到逻辑，只调用 [CheckinService] 与 [RuleRepository]。
 */
@Composable
fun SiteDetailScreen(
    siteId: Long,
    siteDao: SiteDao,
    accountDao: AccountDao,
    logDao: LogDao,
    ruleRepository: RuleRepository,
    cookieCipher: CookieCipher,
    autoLogin: Boolean = false,
    onBack: () -> Unit
) {
    // 初始值必须是 null 而不是 emptyList()：Room 的首次查询是异步的，
    // 用 emptyList() 当初始值会让首帧误判「站点不存在」而立刻 onBack()，
    // 表现就是点站点行"没反应"。null = 还在查，空列表 = 真的没有。
    val siteFlow = remember(siteDao) { siteDao.observeAll().map<List<Site>, List<Site>?> { it } }
    val sitesState by siteFlow.collectAsStateWithLifecycle(initialValue = null)
    val sites = sitesState ?: return
    val site = sites.firstOrNull { it.id == siteId }
    if (site == null) {
        LaunchedEffect(siteId) { onBack() }
        return
    }

    val palette = iosPalette()
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val browser = remember { BrowserController(context) }
    val accounts by accountDao.observeBySite(siteId).collectAsStateWithLifecycle(emptyList())
    val logs by logDao.observeBySite(siteId, 20).collectAsStateWithLifecycle(emptyList())

    var running by remember { mutableStateOf(false) }
    var lastResult by remember { mutableStateOf<CheckinResult?>(null) }
    var showBrowser by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var showRuleEditor by remember { mutableStateOf(false) }
    var showAddAccount by remember { mutableStateOf(false) }
    var pendingDeleteSite by remember { mutableStateOf(false) }

    DisposableEffect(Unit) { onDispose { browser.destroy() } }

    // 从 checkinbox://auth 深链回来时直接开内置浏览器补登录（Firefox 的 Cookie 读不到）。
    LaunchedEffect(autoLogin) {
        if (autoLogin) {
            recording = false
            showBrowser = true
        }
    }

    if (showBrowser) {
        BrowserScreen(
            site = site,
            recording = recording,
            onClose = {
                val cookie = browser.cookiesFor(site.url)
                showBrowser = false
                recording = false
                if (!cookie.isNullOrBlank()) {
                    scope.launch { saveCookie(accountDao, cookieCipher, site, cookie) }
                }
            },
            onPicked = { selector, _ ->
                scope.launch {
                    val current = ruleRepository.read(site) ?: Rule(
                        id = "recorded-" + site.id,
                        source = Rule.SOURCE_RECORDED,
                        match = listOf(hostOf(site.url))
                    )
                    val draft = current.copy(
                        source = Rule.SOURCE_RECORDED,
                        match = if (current.match.isEmpty()) listOf(hostOf(site.url)) else current.match,
                        actions = current.actions + com.checkinbox.engine.RuleAction(
                            type = com.checkinbox.engine.ActionType.CLICK,
                            selector = selector
                        )
                    )
                    ruleRepository.save(site, draft)
                    recording = false
                    showBrowser = false
                    showRuleEditor = true
                }
            },
            onOpenInFirefox = { url -> openInFirefox(context, url, site.id) }
        )
        return
    }

    if (showRuleEditor) {
        RuleEditorScreen(
            site = site,
            ruleRepository = ruleRepository,
            onBack = { showRuleEditor = false }
        )
        return
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                contentDescription = "返回",
                tint = IosColors.Blue,
                modifier = Modifier.size(20.dp).clickable { onBack() }.padding(start = 8.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(site.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            SectionHeader("站点")
            SectionCard {
                IosRow(title = "网址", subtitle = site.url)
                IosDivider()
                IosRow(
                    title = "上次结果",
                    trailing = { StatusPill(site.lastStatus) },
                    subtitle = site.lastRunAt?.let { formatTime(it) } ?: "还没有执行过"
                )
            }

            SectionHeader("操作")
            SectionCard {
                IosRow(
                    title = if (running) "正在签到…" else "立即签到",
                    subtitle = if (running) "页面加载中，请稍候" else "使用当前规则或自动识别执行一次",
                    leading = {
                        if (running) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = IosColors.Blue
                            )
                        } else {
                            Icon(Icons.Rounded.PlayArrow, null, tint = IosColors.Green, modifier = Modifier.size(22.dp))
                        }
                    },
                    onClick = if (running) null else ({
                        running = true
                        lastResult = null
                        scope.launch {
                            val service = CheckinService(siteDao, accountDao, logDao, cookieCipher)
                            val result = service.checkin(site, browser)
                            lastResult = result
                            running = false
                        }
                    })
                )
                IosDivider()
                IosRow(
                    title = "登录并保存 Cookie",
                    subtitle = "在内置浏览器里登录，完成后自动加密保存",
                    onClick = { recording = false; showBrowser = true }
                )
                IosDivider()
                IosRow(
                    title = "用 Firefox 打开",
                    subtitle = "跳转系统浏览器完成验证码或第三方登录",
                    onClick = { openInFirefox(context, site.url, site.id) }
                )
            }

            lastResult?.let { result ->
                SectionHeader("本次结果")
                SectionCard {
                    IosRow(
                        title = result.message.ifBlank { "已执行" },
                        trailing = { StatusPill(result.status) }
                    )
                }
            }

            SectionHeader("账号（" + accounts.size + "）")
            SectionCard {
                if (accounts.isEmpty()) {
                    IosRow(title = "还没有保存的登录态", subtitle = "先登录一次，或手动粘贴 Cookie")
                } else {
                    accounts.forEachIndexed { index, account ->
                        IosRow(
                            title = account.label.ifBlank { "账号 " + account.id },
                            subtitle = buildString {
                                append("累计 ").append(account.totalCount).append(" 次")
                                account.lastCheckinAt?.let { append(" · 上次 ").append(formatTime(it)) }
                            },
                            trailing = {
                                Text(
                                    "删除",
                                    color = IosColors.Red,
                                    fontSize = 14.sp,
                                    modifier = Modifier.clickable { scope.launch { accountDao.delete(account) } }
                                )
                            }
                        )
                        if (index != accounts.lastIndex) IosDivider()
                    }
                }
                IosDivider()
                IosRow(
                    title = "手动粘贴 Cookie",
                    leading = { Icon(Icons.Rounded.Add, null, tint = IosColors.Blue, modifier = Modifier.size(20.dp)) },
                    onClick = { showAddAccount = true }
                )
            }

            SectionHeader("规则")
            SectionCard {
                val rule = ruleRepository.read(site)
                IosRow(
                    title = if (rule == null) "自动识别（无规则）" else "已有规则 · " + rule.actions.size + " 个动作",
                    subtitle = when {
                        rule == null -> "签到时会按关键词自动找入口，建议录制一条更稳"
                        else -> "来源：" + rule.source + " · 域名：" + rule.match.joinToString(", ")
                    },
                    onClick = { showRuleEditor = true }
                )
                IosDivider()
                IosRow(
                    title = "录制规则",
                    subtitle = "在真实页面上点一下签到按钮",
                    onClick = { recording = true; showBrowser = true }
                )
                if (rule != null) {
                    IosDivider()
                    IosRow(
                        title = "清除规则",
                        subtitle = "清除后回到自动识别",
                        onClick = { scope.launch { ruleRepository.clear(site) } }
                    )
                }
            }

            SectionHeader("最近记录")
            SectionCard {
                if (logs.isEmpty()) {
                    IosRow(title = "还没有记录")
                } else {
                    logs.forEachIndexed { index, log ->
                        LogLine(log)
                        if (index != logs.lastIndex) IosDivider()
                    }
                }
            }

            SectionHeader("危险区")
            SectionCard {
                IosRow(
                    title = "删除站点",
                    subtitle = "账号、Cookie 与记录一并删除",
                    onClick = { pendingDeleteSite = true }
                )
            }
            Spacer(Modifier.height(28.dp))
        }
    }

    if (showAddAccount) {
        AddAccountDialog(
            onDismiss = { showAddAccount = false },
            onConfirm = { label, cookie ->
                scope.launch {
                    saveCookie(accountDao, cookieCipher, site, cookie, label)
                    showAddAccount = false
                }
            }
        )
    }

    if (pendingDeleteSite) {
        ConfirmDialog(
            title = "删除「" + site.name + "」？",
            message = "站点下的账号、Cookie 与签到记录会一并删除，无法恢复。",
            confirmText = "删除",
            onDismiss = { pendingDeleteSite = false },
            onConfirm = {
                scope.launch {
                    siteDao.delete(site)
                    pendingDeleteSite = false
                    onBack()
                }
            }
        )
    }
}

@Composable
private fun LogLine(log: CheckinLog) {
    val palette = iosPalette()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(log.message.ifBlank { log.status }, fontSize = 15.sp, color = palette.text, maxLines = 2)
            Text(formatTime(log.ts), fontSize = 12.sp, color = palette.secondary)
        }
        StatusPill(log.status)
    }
}

@Composable
private fun AddAccountDialog(onDismiss: () -> Unit, onConfirm: (String, String) -> Unit) {
    var label by remember { mutableStateOf("") }
    var cookie by remember { mutableStateOf("") }
    val palette = iosPalette()
    val valid = cookie.contains('=')

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().background(palette.card, RoundedCornerShape(16.dp)).padding(20.dp)
        ) {
            Text("粘贴 Cookie", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = palette.text)
            Spacer(Modifier.height(6.dp))
            Text("从浏览器开发者工具复制整段 Cookie，形如 a=1; b=2", fontSize = 12.sp, color = palette.secondary)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("备注（可空）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = cookie,
                onValueChange = { cookie = it },
                label = { Text("Cookie") },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消", color = IosColors.Blue) }
                TextButton(enabled = valid, onClick = { onConfirm(label.trim(), cookie.trim()) }) {
                    Text("保存", color = if (valid) IosColors.Blue else IosColors.Gray)
                }
            }
        }
    }
}

private suspend fun saveCookie(
    accountDao: AccountDao,
    cookieCipher: CookieCipher,
    site: Site,
    cookie: String,
    label: String = "默认账号"
) {
    val normalized = CookieCodec.normalize(cookie)
    if (normalized.isBlank()) return
    val existing = accountDao.bySite(site.id).firstOrNull { it.label == label }
    val cipher = cookieCipher.encrypt(normalized, site.id)
    if (existing == null) {
        accountDao.insert(Account(siteId = site.id, label = label, cookieCipher = cipher))
    } else {
        accountDao.update(existing.copy(cookieCipher = cipher))
    }
}

fun hostOf(url: String): String = runCatching {
    java.net.URI(url).host ?: url
}.getOrDefault(url)

private fun formatTime(ts: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))

private fun openInFirefox(context: android.content.Context, url: String, siteId: Long) {
    // 优先跳系统 Firefox，其次 Custom Tabs，最后退回 ACTION_VIEW（见 FirefoxLauncher）。
    com.checkinbox.webview.FirefoxLauncher.openLogin(context, url, siteId)
}