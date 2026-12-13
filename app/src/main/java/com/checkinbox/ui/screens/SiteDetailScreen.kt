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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.checkinbox.CheckinBoxApp
import com.checkinbox.data.Account
import com.checkinbox.data.AccountDao
import com.checkinbox.data.CheckinLog
import com.checkinbox.data.CheckinStatus
import com.checkinbox.data.LogDao
import com.checkinbox.data.LoginType
import com.checkinbox.data.SettingsStore
import com.checkinbox.data.Site
import com.checkinbox.data.SiteDao
import com.checkinbox.domain.CheckinService
import com.checkinbox.diag.CrashLogger
import com.checkinbox.domain.LoginSaver
import com.checkinbox.domain.PacePolicy
import com.checkinbox.domain.RuleRepository
import com.checkinbox.engine.CheckinResult
import com.checkinbox.engine.Rule
import com.checkinbox.engine.WaitHint
import com.checkinbox.security.CookieCipher
import com.checkinbox.ui.components.ConfirmDialog
import com.checkinbox.ui.components.IosDivider
import com.checkinbox.ui.components.IosRow
import com.checkinbox.ui.components.SectionCard
import com.checkinbox.ui.components.SectionHeader
import com.checkinbox.ui.components.StatusPill
import com.checkinbox.ui.theme.IosColors
import com.checkinbox.ui.theme.iosPalette
import com.checkinbox.webview.BrowserController
import com.checkinbox.webview.ProxyApplier
import com.checkinbox.webview.ProxyPlanGate
import com.checkinbox.webview.ProxyRoute
import com.checkinbox.webview.Route
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flowOf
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
    // 从批量清单的「继续」进来：直接开浏览器并用现有会话重跑判定（用户已在那里过完验证）。
    resumeOnOpen: Boolean = false,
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
    // WebView 的代理是进程级的（整个 App 一份配置），这里只读全局设置来展示摘要；
    // 站点自己的选择存在 Site.proxyMode 里，最终由 ProxyRoute.plan 汇总成那份全局配置。
    val app = context.applicationContext as? CheckinBoxApp
    val proxyEnabledFlow = remember(app) {
        app?.settings?.observeBoolean(SettingsStore.KEY_PROXY_ENABLED) ?: flowOf(false)
    }
    val proxySpecFlow = remember(app) {
        app?.settings?.observeString(SettingsStore.KEY_PROXY_SPEC) ?: flowOf("")
    }
    val globalProxyEnabled by proxyEnabledFlow.collectAsStateWithLifecycle(initialValue = false)
    val globalProxySpec by proxySpecFlow.collectAsStateWithLifecycle(initialValue = "")
    val proxyRoute = ProxyRoute.resolve(
        mode = site.proxyMode,
        globalEnabled = globalProxyEnabled,
        globalSpec = globalProxySpec,
        proxySupported = ProxyApplier.isSupported()
    )
    val proxySubtitle = buildString {
        append(ProxyRoute.modeLabel(site.proxyMode))
        append(" · ")
        if (globalProxyEnabled) {
            append("全局代理已开启（")
            append(ProxyRoute.normalizeSpec(globalProxySpec) ?: "未填地址")
            append("）")
        } else {
            append("全局代理已关闭")
        }
        if (proxyRoute is Route.Unsupported) {
            append(" · ")
            append(proxyRoute.reason)
        }
    }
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
    var showProxyDialog by remember { mutableStateOf(false) }
    var showPaceDialog by remember { mutableStateOf(false) }
    var proxyNotice by remember { mutableStateOf<String?>(null) }
    var showPasswordLogin by remember { mutableStateOf(false) }
    var pendingLoginName by remember { mutableStateOf("") }
    // 密码只活在这一屏的内存里：进 BrowserScreen 注入完立即清空，永不落库、不写日志。
    var pendingPassword by remember { mutableStateOf("") }
    var loginMode by remember { mutableStateOf(LoginType.COOKIE) }
    var showOauthLogin by remember { mutableStateOf(false) }
    var pendingOauthProvider by remember { mutableStateOf("") }
    var pendingOauthSelector by remember { mutableStateOf("") }
    // 详情页最近结果是「人机验证」时，开浏览器过完验证后回跳再跑一次（不重载页面）。
    var resumeAfterLogin by remember { mutableStateOf(false) }

    DisposableEffect(Unit) { onDispose { browser.destroy() } }

    // 从 checkinbox://auth 深链回来时直接开内置浏览器补登录（Firefox 的 Cookie 读不到）。
    LaunchedEffect(autoLogin) {
        if (autoLogin) {
            recording = false
            showBrowser = true
        }
    }

    // 批量清单里点「继续」进来的：先开浏览器（会话还在），由用户自己再点一次顶栏「继续」
    // 触发重跑判定——不自动开跑，避免页面还没加载完就判一轮、也避免绕过用户确认。
    // 用 rememberSaveable 记一次：转屏重建时不要又把浏览器弹出来。
    var resumeHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(resumeOnOpen) {
        if (resumeOnOpen && !resumeHandled) {
            resumeHandled = true
            recording = false
            resumeAfterLogin = true
            showBrowser = true
        }
    }

    // 「立即签到」与「已完成验证，继续签到」共用的执行体：同一套代理闸门与落库口径。
    // target 是本次要跑的 WebView：普通签到用详情页自己的 browser；验证接力用用户刚过完
    // 人机验证的那个浏览器实例（会话与 Cookie 都还在）。resume=true 时复用现有会话、不重载页面，
    // 跑完自动收起浏览器，回到详情页展示结果。
    val runCheckin: (BrowserController, Boolean) -> Unit = { target, resume ->
        running = true
        lastResult = null
        proxyNotice = null
        scope.launch {
            try {
                // 先应用一次进程级代理计划（幂等：计划没变时只是一次查询），再确认本站能不能走。
                val gate = ProxyPlanGate.ensure(context)
                val routeNow = ProxyRoute.resolve(
                    mode = site.proxyMode,
                    globalEnabled = gate.enabled,
                    globalSpec = gate.spec,
                    proxySupported = ProxyApplier.isSupported()
                )
                val blocked = when {
                    routeNow is Route.Unsupported -> routeNow.reason
                    routeNow is Route.Proxy && !gate.ok -> gate.failure ?: "代理配置没有生效"
                    else -> null
                }
                if (blocked != null) {
                    // 宁可明确失败，也不静默直连（「始终走代理」的站点直连可能直接触发风控）。
                    proxyNotice = blocked + "；为避免直连，本次没有执行签到"
                    return@launch
                }
                val service = CheckinService(siteDao, accountDao, logDao, cookieCipher)
                // 验证接力不重载页面：刚过完人机验证的会话要原样复用，重载会把验证状态冲掉。
                lastResult = service.checkin(site, target, reload = !resume)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 任何意外都不能让界面卡在「执行中」：明确记失败，并留下诊断线索。
                CrashLogger.event("checkin", "签到执行异常", e)
                lastResult = CheckinResult.Failed(e.message ?: "执行异常")
            } finally {
                running = false
                // 接力跑完（无论成败）都收起浏览器：会话已经用过，留着只会让用户以为还没结束。
                if (resume) {
                    resumeAfterLogin = false
                    showBrowser = false
                }
            }
        }
    }

    if (showBrowser) {
        BrowserScreen(
            site = site,
            recording = recording,
            onClose = { cookie ->
                showBrowser = false
                recording = false
                if (!cookie.isNullOrBlank()) {
                    // 保存 Cookie 失败（Keystore 失效等）不能穿出协程，否则整个进程被杀。
                    // 按本次登录方式分流：账号密码记 loginName，第三方记 oauthProvider，其余走 Cookie。
                    val mode = when (loginMode) {
                        LoginType.PASSWORD -> LoginType.PASSWORD
                        LoginType.OAUTH -> LoginType.OAUTH
                        else -> LoginType.COOKIE
                    }
                    val name = if (mode == LoginType.PASSWORD) pendingLoginName else ""
                    val provider = if (mode == LoginType.OAUTH) pendingOauthProvider else ""
                    scope.launch {
                        runCatching {
                            LoginSaver.save(
                                accountDao, cookieCipher, site, cookie,
                                loginType = mode,
                                loginName = name,
                                oauthProvider = provider
                            )
                        }
                            .onFailure {
                                CrashLogger.event("cookie", "登录后自动保存 Cookie 失败", it)
                                proxyNotice = "Cookie 保存失败：" + (it.message ?: it.javaClass.simpleName)
                            }
                    }
                }
                pendingLoginName = ""
                pendingPassword = ""
                pendingOauthProvider = ""
                pendingOauthSelector = ""
                loginMode = LoginType.COOKIE
                // 只是关掉浏览器、没点「继续」：只清标志，不自动跑签到。
                resumeAfterLogin = false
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
            onOpenInFirefox = { url -> openInFirefox(context, url, site.id) },
            loginMode = loginMode,
            loginName = pendingLoginName,
            password = pendingPassword,
            onPasswordConsumed = { pendingPassword = "" },
            loginSpec = ruleRepository.read(site)?.loginSpec,
            oauthSelector = pendingOauthSelector,
            onResumeCheckin = if (resumeAfterLogin) {
                // 标志留给 runCheckin 的 finally 清：中途清掉会让顶栏「继续」按钮在跑的时候消失。
                { target -> runCheckin(target, true) }
            } else null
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
                IosDivider()
                IosRow(
                    title = "代理",
                    subtitle = proxySubtitle,
                    trailing = {
                        Text(
                            "修改",
                            fontSize = 14.sp,
                            color = if (proxyRoute is Route.Unsupported) IosColors.Orange else IosColors.Blue
                        )
                    },
                    onClick = { showProxyDialog = true }
                )
            }

            SectionHeader("签到节奏")
            SectionCard {
                IosRow(
                    title = "最小签到间隔",
                    subtitle = if (PacePolicy.minIntervalMinutes(site.minIntervalMinutes) <= 0) {
                        "不限制，每次都会签到"
                    } else {
                        "距上次不足 " + PacePolicy.durationText(site.minIntervalMinutes) + " 时跳过"
                    },
                    trailing = {
                        Text(
                            if (PacePolicy.minIntervalMinutes(site.minIntervalMinutes) <= 0) "不限" else PacePolicy.durationText(site.minIntervalMinutes),
                            fontSize = 14.sp,
                            color = IosColors.Blue
                        )
                    },
                    onClick = { showPaceDialog = true }
                )
                IosDivider()
                IosRow(
                    title = "动作停顿",
                    subtitle = "每步点击后等待页面反应的毫秒数",
                    trailing = {
                        Text(
                            PacePolicy.actionDelayMs(site.actionDelayMs).toString() + " ms",
                            fontSize = 14.sp,
                            color = IosColors.Blue
                        )
                    },
                    onClick = { showPaceDialog = true }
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
                    onClick = if (running) null else ({ runCheckin(browser, false) })
                )
                IosDivider()
                IosRow(
                    title = "登录并保存 Cookie",
                    subtitle = "在内置浏览器里登录，完成后自动加密保存",
                    onClick = { recording = false; showBrowser = true }
                )
                IosDivider()
                if (WaitHint.isVerifyHint((lastResult as? CheckinResult.NeedLogin)?.message)) {
                    IosRow(
                        title = "已完成验证，继续签到",
                        subtitle = "在浏览器里过完人机验证后，回来再跑一次",
                        onClick = { resumeAfterLogin = true; recording = false; showBrowser = true }
                    )
                    IosDivider()
                }
                IosRow(
                    title = "账号密码登录",
                    subtitle = "用站点账号登录，密码不会保存",
                    onClick = { loginMode = LoginType.PASSWORD; showPasswordLogin = true }
                )
                IosDivider()
                IosRow(
                    title = "用第三方账号登录",
                    subtitle = "GitHub / Google 等，登录成功后自动保存",
                    onClick = { loginMode = LoginType.OAUTH; showOauthLogin = true }
                )
                IosDivider()
                IosRow(
                    title = "用 Firefox 打开",
                    subtitle = "跳转系统浏览器完成验证码或第三方登录",
                    onClick = { openInFirefox(context, site.url, site.id) }
                )
                proxyNotice?.let { notice ->
                    IosDivider()
                    Text(
                        notice,
                        fontSize = 13.sp,
                        color = IosColors.Orange,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }

            lastResult?.let { result ->
                SectionHeader("本次结果")
                SectionCard {
                    IosRow(
                        title = result.message?.ifBlank { "已执行" } ?: "已执行",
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
                                // 徽标：本次登录态是怎么来的（Cookie / 账号 / 第三方）
                                append(LoginType.displayName(account.loginType))
                                if (account.loginType == LoginType.PASSWORD) {
                                    account.loginName?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                                }
                                if (account.loginType == LoginType.OAUTH) {
                                    account.oauthProvider?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                                }
                                append(" · 累计 ").append(account.totalCount).append(" 次")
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
                    runCatching {
                        LoginSaver.save(
                            accountDao, cookieCipher, site, cookie,
                            loginType = LoginType.COOKIE,
                            label = label
                        )
                    }
                        .onSuccess { showAddAccount = false }
                        .onFailure {
                            CrashLogger.event("cookie", "手动保存 Cookie 失败", it)
                            proxyNotice = "Cookie 保存失败：" + (it.message ?: it.javaClass.simpleName)
                        }
                }
            }
        )
    }

    if (showPasswordLogin) {
        PasswordLoginSheet(
            hasRule = ruleRepository.read(site)?.loginSpec != null,
            onDismiss = { showPasswordLogin = false },
            onConfirm = { name, pass ->
                // 只留在内存：进浏览器注入后 BrowserScreen 回调把密码清空。
                pendingLoginName = name
                pendingPassword = pass
                loginMode = LoginType.PASSWORD
                showPasswordLogin = false
                recording = false
                showBrowser = true
            }
        )
    }

    if (showOauthLogin) {
        OAuthLoginSheet(
            buttons = ruleRepository.read(site)?.loginSpec?.oauthButtons.orEmpty(),
            onDismiss = { showOauthLogin = false },
            onConfirm = { provider, selector ->
                pendingOauthProvider = provider
                pendingOauthSelector = selector
                loginMode = LoginType.OAUTH
                showOauthLogin = false
                recording = false
                showBrowser = true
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

    if (showProxyDialog) {
        ProxyModeDialog(
            siteName = site.name,
            current = site.proxyMode,
            globalEnabled = globalProxyEnabled,
            globalSpec = globalProxySpec,
            onDismiss = { showProxyDialog = false },
            onPick = { mode ->
                showProxyDialog = false
                scope.launch {
                    siteDao.update(site.copy(proxyMode = ProxyRoute.effectiveMode(mode)))
                    // 站点模式变了 → 立刻重算整份进程级计划，不用等下次打开页面。
                    val gate = ProxyPlanGate.ensure(context)
                    proxyNotice = gate.failure
                }
            }
        )
    }

    if (showPaceDialog) {
        PaceDialog(
            minInterval = site.minIntervalMinutes,
            actionDelay = site.actionDelayMs,
            onDismiss = { showPaceDialog = false },
            onConfirm = { newMinInterval, newActionDelay ->
                showPaceDialog = false
                scope.launch {
                    siteDao.update(
                        site.copy(
                            minIntervalMinutes = PacePolicy.minIntervalMinutes(newMinInterval),
                            actionDelayMs = PacePolicy.actionDelayMs(newActionDelay)
                        )
                    )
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
            Text(log.message?.ifBlank { log.status } ?: log.status, fontSize = 15.sp, color = palette.text, maxLines = 2)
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



/**
 * 账号密码登录。
 *
 * 安全约定（R6）：密码只在这个 Dialog 与 BrowserScreen 的注入之间以内存字符串存在，
 * 注入完成后立即清空；不进 rememberSaveable、不写日志、不进 CrashLogger、不落库。
 * 站点若没有 loginSpec（没有可用的账号/密码选择器），这里就直说，让用户去页面里手动登录。
 */
@Composable
private fun PasswordLoginSheet(
    hasRule: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var reveal by remember { mutableStateOf(false) }
    val palette = iosPalette()
    val valid = name.isNotBlank() && pass.isNotEmpty()

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().background(palette.card, RoundedCornerShape(16.dp)).padding(20.dp)
        ) {
            Text("账号密码登录", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = palette.text)
            Spacer(Modifier.height(6.dp))
            Text(
                "在 App 内置浏览器里填写并提交，登录成功后会保存 Cookie。" +
                    "密码只在内存里用一次，不会保存。",
                fontSize = 12.sp,
                color = palette.secondary
            )
            if (!hasRule) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "本站还没有登录规则，自动填表不可用；进入页面后请手动登录，再点「完成」保存。",
                    fontSize = 12.sp,
                    color = IosColors.Orange
                )
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("账号 / 邮箱") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = pass,
                onValueChange = { pass = it },
                label = { Text("密码") },
                singleLine = true,
                visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    Text(
                        if (reveal) "隐藏" else "显示",
                        fontSize = 12.sp,
                        color = IosColors.Blue,
                        modifier = Modifier.clickable { reveal = !reveal }
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消", color = IosColors.Blue) }
                TextButton(enabled = valid, onClick = { onConfirm(name.trim(), pass) }) {
                    Text("登录", color = if (valid) IosColors.Blue else IosColors.Gray)
                }
            }
        }
    }
}

@Composable
private fun OAuthLoginSheet(
    buttons: List<com.checkinbox.engine.OAuthButton>,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    val palette = iosPalette()
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().background(palette.card, RoundedCornerShape(16.dp)).padding(20.dp)
        ) {
            Text("第三方账号登录", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = palette.text)
            Spacer(Modifier.height(6.dp))
            Text(
                "只替你点开第三方登录按钮，授权流程请在页面里自己完成；" +
                    "完成后点「完成」保存 Cookie。",
                fontSize = 12.sp,
                color = palette.secondary
            )
            if (buttons.isEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "本站规则里没有登记第三方登录按钮，可以直接在页面里手动登录，完成后点「完成」。",
                    fontSize = 12.sp,
                    color = IosColors.Orange
                )
            } else {
                Spacer(Modifier.height(8.dp))
                buttons.forEach { button ->
                    IosRow(
                        title = button.label.ifBlank { button.provider },
                        subtitle = button.provider,
                        onClick = { onConfirm(button.provider, button.selector) }
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消", color = IosColors.Blue) }
            }
        }
    }
}

/**
 * 签到节奏。两个数值输入：最小签到间隔（分钟）与动作停顿（毫秒）。
 * 写入前先经 PacePolicy 收敛（负值/越界回落），保证库里的值永远合法。
 */
@Composable
private fun PaceDialog(
    minInterval: Int,
    actionDelay: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit
) {
    var minText by remember { mutableStateOf(if (minInterval <= 0) "" else minInterval.toString()) }
    var delayText by remember { mutableStateOf(actionDelay.toString()) }
    val palette = iosPalette()
    val minValid = minText.isBlank() || (minText.toIntOrNull() ?: -1) >= 0
    val delayValid = (delayText.toIntOrNull() ?: -1) >= 0
    val valid = minValid && delayValid

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().background(palette.card, RoundedCornerShape(16.dp)).padding(20.dp)
        ) {
            Text("签到节奏", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = palette.text)
            Spacer(Modifier.height(6.dp))
            Text(
                "控制本站的签到频率与每步等待。最小间隔设 0 表示不限制；" +
                    "动作停顿是每次点击后等页面反应的毫秒数。",
                fontSize = 12.sp,
                color = palette.secondary
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = minText,
                onValueChange = { minText = it },
                label = { Text("最小签到间隔（分钟，0 = 不限）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = !minValid,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = delayText,
                onValueChange = { delayText = it },
                label = { Text("动作停顿（毫秒，默认 800）") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = !delayValid,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消", color = IosColors.Blue) }
                TextButton(
                    enabled = valid,
                    onClick = { onConfirm(minText.trim().toIntOrNull() ?: 0, delayText.trim().toIntOrNull() ?: PacePolicy.DEFAULT_ACTION_DELAY_MS) }
                ) {
                    Text("保存", color = if (valid) IosColors.Blue else IosColors.Gray)
                }
            }
        }
    }
}

fun hostOf(url: String): String = runCatching {
    java.net.URI(url).host ?: url
}.getOrDefault(url)

private fun formatTime(ts: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(ts))

/**
 * 代理模式三选一。点一行就立即写回（不再要"保存"）。
 *
 * 这里必须把"进程级"讲清楚：WebView 的 ProxyController 对整个 App 只有一份配置，
 * 不存在"这个 WebView 走代理、那个 WebView 直连"的 API。所以站点上选的其实是
 * "签到这个站时该怎么走"，最终会汇总成一份全站共享的代理计划（见 [ProxyRoute.plan]）。
 */
@Composable
private fun ProxyModeDialog(
    siteName: String,
    current: Int,
    globalEnabled: Boolean,
    globalSpec: String,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit
) {
    val palette = iosPalette()
    val supported = ProxyApplier.isSupported()
    val reverseSupported = ProxyApplier.isReverseBypassSupported()
    val selected = ProxyRoute.effectiveMode(current)

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth()
                .background(palette.card, RoundedCornerShape(16.dp))
                .padding(horizontal = 20.dp, vertical = 18.dp)
        ) {
            Text("代理", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = palette.text)
            Spacer(Modifier.height(6.dp))
            Text(
                "「" + siteName + "」签到时的走法。WebView 代理是进程级的，全 App 只有一份配置，" +
                    "保存后会在下一次签到前统一生效。",
                fontSize = 12.sp,
                color = palette.secondary
            )
            Spacer(Modifier.height(12.dp))
            for (mode in listOf(ProxyRoute.MODE_FOLLOW_GLOBAL, ProxyRoute.MODE_ALWAYS_PROXY, ProxyRoute.MODE_ALWAYS_DIRECT)) {
                if (mode != ProxyRoute.MODE_FOLLOW_GLOBAL) IosDivider()
                Row(
                    Modifier.fillMaxWidth().clickable { onPick(mode) }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(ProxyRoute.modeLabel(mode), fontSize = 16.sp, color = palette.text)
                        Spacer(Modifier.height(2.dp))
                        Text(ProxyRoute.modeHint(mode), fontSize = 12.sp, color = palette.secondary)
                    }
                    if (mode == selected) {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = "已选中",
                            tint = IosColors.Blue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            IosDivider()
            Spacer(Modifier.height(10.dp))
            Text(proxyGlobalSummary(globalEnabled, globalSpec), fontSize = 12.sp, color = palette.secondary)
            if (!supported) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "本机 WebView 不支持代理设置（ProxyController 不可用），只能直连。",
                    fontSize = 12.sp,
                    color = IosColors.Orange
                )
            } else if (!reverseSupported) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "本机不支持按域名白名单：全局代理开着时，「始终直连」的站点会绕过代理，" +
                        "「始终走代理」按全局走。",
                    fontSize = 12.sp,
                    color = IosColors.Orange
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消", color = IosColors.Blue) }
            }
        }
    }
}

/** 全局代理状态摘要（对话框底部一行，别让用户猜全局开关是什么状态）。 */
private fun proxyGlobalSummary(enabled: Boolean, spec: String): String {
    val normalized = ProxyRoute.normalizeSpec(spec)
    return when {
        enabled && normalized != null -> "全局代理：已开启 · " + normalized
        enabled -> "全局代理：已开启 · 但还没填写代理地址"
        else -> "全局代理：已关闭 · 默认全部直连"
    }
}

private fun openInFirefox(context: android.content.Context, url: String, siteId: Long) {
    // 优先跳系统 Firefox，其次 Custom Tabs，最后退回 ACTION_VIEW（见 FirefoxLauncher）。
    com.checkinbox.webview.FirefoxLauncher.openLogin(context, url, siteId)
}