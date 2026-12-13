package com.checkinbox

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.checkinbox.data.SettingsStore
import com.checkinbox.diag.CrashLogger
import com.checkinbox.domain.AuthDeepLink
import com.checkinbox.domain.BatchCheckinRunner
import com.checkinbox.domain.CheckinService
import com.checkinbox.ui.components.IosIcon
import com.checkinbox.ui.components.PrimaryButton
import com.checkinbox.ui.screens.LogsScreen
import com.checkinbox.ui.screens.RuleLibraryScreen
import com.checkinbox.ui.screens.SelfCheckScreen
import com.checkinbox.ui.screens.SiteDetailScreen
import com.checkinbox.ui.screens.SettingsScreen
import com.checkinbox.ui.screens.SitesScreen
import com.checkinbox.ui.theme.CheckinBoxTheme
import com.checkinbox.ui.theme.IosColors
import com.checkinbox.ui.theme.iosPalette
import com.checkinbox.webview.ProxyPlanGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private companion object {
        /** 切后台超过这个时长，回前台要重新验证（AGENTS.md §8）。 */
        const val LOCK_AFTER_BACKGROUND_MS = 3 * 60 * 1000L
    }

    private lateinit var app: CheckinBoxApp
    private val locked = mutableStateOf(false)

    /** 用户在设置里是否开了生物识别锁（关着就不该因为切后台而突然上锁）。 */
    @Volatile
    private var biometricLockEnabled = false

    /** 切到后台的时刻；回前台超过 3 分钟就重新上锁（AGENTS.md §8）。 */
    @Volatile
    private var backgroundedAt = 0L

    /** 深链 checkinbox://auth 带回来的目标站点；由 Compose 侧消费后清空。 */
    private val authRequest = mutableStateOf<AuthDeepLink.Request?>(null)
    private val notifySiteRequest = mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        app = application as CheckinBoxApp

        // 生物识别默认关：只有用户在设置里打开、且设备可用时才上锁。
        lifecycleScope.launch {
            val enabled = app.settings.getBoolean(SettingsStore.KEY_BIOMETRIC_LOCK)
            biometricLockEnabled = enabled
            val canAuth = BiometricManager.from(this@MainActivity)
                .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
                BiometricManager.BIOMETRIC_SUCCESS
            locked.value = enabled && canAuth
        }

        handleAuthIntent(intent)
        handleNotificationIntent(intent)

        // 进 App 先算一次全站代理计划：站点模式改动后不必等到下次加载页面才生效。
        // 失败不打扰用户（详情页/浏览器加载前都会再 ensure 一次并如实报错）。
        lifecycleScope.launch(Dispatchers.IO) { ProxyPlanGate.ensure(applicationContext) }

        setContent {
            CheckinBoxTheme {
                val isLocked by locked
                if (isLocked) {
                    LockScreen(onUnlock = { requestUnlock() })
                } else {
                    val request by authRequest
                    val notifySite by notifySiteRequest
                    MainTabs(app, request, notifySite) {
                        authRequest.value = null
                        notifySiteRequest.value = null
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (biometricLockEnabled) backgroundedAt = System.currentTimeMillis()
    }

    override fun onResume() {
        super.onResume()
        // 切后台超过 3 分钟：回前台重新验证一次指纹，避免手机递给别人后直接看到 Cookie。
        val left = backgroundedAt
        if (biometricLockEnabled && left > 0L && System.currentTimeMillis() - left > LOCK_AFTER_BACKGROUND_MS) {
            locked.value = true
        }
        backgroundedAt = 0L
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthIntent(intent)
        handleNotificationIntent(intent)
    }

    /**
     * 解析 checkinbox://auth?site=<站点 id>&url=<站点网址>。
     * 系统 Firefox 的 Cookie 读不到（硬边界），所以回跳的语义是"回到 App 并在内置浏览器里补一次登录"，
     * 不是"把 Firefox 的登录态搬过来"。
     */
    private fun handleAuthIntent(intent: Intent?) {
        val request = AuthDeepLink.parse(intent?.data?.toString()) ?: return
        authRequest.value = request
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val id = intent?.getLongExtra(com.checkinbox.notify.CheckinNotifier.EXTRA_SITE_ID, -1L) ?: -1L
        if (id > 0L) notifySiteRequest.value = id
    }

    private fun requestUnlock() {
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    locked.value = false
                }

                // 用户取消 / 指纹被系统锁定 / 硬件不可用：保持锁屏，绝不因为验证失败就放行。
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    locked.value = true
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("解锁签到盒")
            .setSubtitle("验证指纹或面容")
            .setNegativeButtonText("取消")
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .build()
        try {
            prompt.authenticate(info)
        } catch (error: Exception) {
            // 指纹弹不出来（设备没有可用传感器、被系统禁用等）时不把用户锁在门外，
            // 但这是「能力失效就放行」，必须留痕，否则等于静默降级掉一把锁。
            CrashLogger.event("biometric", "生物识别弹不出来，本次放行并记录", error)
            locked.value = false
        }
    }

    @Composable
    private fun MainTabs(
        app: CheckinBoxApp,
        authRequest: AuthDeepLink.Request?,
        notifySite: Long?,
        onConsumed: () -> Unit
    ) {
        var tab by rememberSaveable { mutableIntStateOf(0) }
        // -1 表示不在详情页；用 Long 哨兵值是为了能直接进 rememberSaveable。
        var detailSiteId by rememberSaveable { mutableLongStateOf(-1L) }
        // 深链回跳后是否直接打开内置浏览器补登录。
        var autoLogin by rememberSaveable { mutableStateOf(false) }
        // 从批量清单的「继续」进来：详情页打开后直接进浏览器等用户过验证。
        var resumeSite by rememberSaveable { mutableStateOf(false) }
        // 规则库是设置页进来的全屏子页，不占用 Tab。
        var ruleLibrary by rememberSaveable { mutableStateOf(false) }
        // 稳定性自检同样是设置页进来的全屏子页。
        var selfCheck by rememberSaveable { mutableStateOf(false) }
        val palette = iosPalette()
        val context = LocalContext.current
        val batchRunner = remember(app) {
            BatchCheckinRunner(
                context = app,
                siteDao = app.db.siteDao(),
                service = CheckinService(
                    siteDao = app.db.siteDao(),
                    accountDao = app.db.accountDao(),
                    logDao = app.db.logDao(),
                    cookieCipher = app.cookieCipher
                )
            )
        }

        LaunchedEffect(authRequest) {
            val request = authRequest ?: return@LaunchedEffect
            val resolved = request.siteId ?: request.siteUrl?.let { url ->
                app.db.siteDao().all().firstOrNull { it.url.trim().equals(url.trim(), ignoreCase = true) }?.id
            }
            if (resolved != null) {
                detailSiteId = resolved
                autoLogin = true
                tab = 0
            }
            onConsumed()
        }

        // 通知点击带回来的站点：直接进站点 Tab 的详情页（不自动开浏览器）。
        LaunchedEffect(notifySite) {
            val siteId = notifySite ?: return@LaunchedEffect
            detailSiteId = siteId
            autoLogin = false
            tab = 0
            onConsumed()
        }

        if (ruleLibrary) {
            BackHandler { ruleLibrary = false }
            RuleLibraryScreen(
                siteDao = app.db.siteDao(),
                logDao = app.db.logDao(),
                ruleRepository = app.ruleRepository,
                onOpenEditor = { siteId -> ruleLibrary = false; detailSiteId = siteId; autoLogin = false },
                onBack = { ruleLibrary = false }
            )
            return
        }

        if (selfCheck) {
            BackHandler { selfCheck = false }
            SelfCheckScreen(
                settings = app.settings,
                onBack = { selfCheck = false }
            )
            return
        }

        if (detailSiteId >= 0L) {
            BackHandler { detailSiteId = -1L }
            SiteDetailScreen(
                siteId = detailSiteId,
                siteDao = app.db.siteDao(),
                accountDao = app.db.accountDao(),
                logDao = app.db.logDao(),
                ruleRepository = app.ruleRepository,
                cookieCipher = app.cookieCipher,
                autoLogin = autoLogin,
                resumeOnOpen = resumeSite,
                onBack = { detailSiteId = -1L; autoLogin = false; resumeSite = false }
            )
            return
        }

        Column(Modifier.fillMaxSize().background(palette.background)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                // Tab 切换用淡入淡出，避免页面硬闪（iOS 换页的观感来源）。
                Crossfade(targetState = tab, animationSpec = tween(durationMillis = 180), label = "tab") { current ->
                    when (current) {
                        0 -> SitesScreen(
                            siteDao = app.db.siteDao(),
                            onOpenSite = { detailSiteId = it; autoLogin = false; resumeSite = false },
                            onResumeSite = { detailSiteId = it; autoLogin = false; resumeSite = true },
                            batchRunner = batchRunner
                        )
                        1 -> LogsScreen(app.db.logDao(), app.db.siteDao())
                        else -> SettingsScreen(
                            settings = app.settings,
                            backupService = app.backupService,
                            onOpenRuleLibrary = { ruleLibrary = true },
                            onOpenSelfCheck = { selfCheck = true }
                        )
                    }
                }
            }
            IosTabBar(selected = tab, onSelect = { tab = it })
        }
    }

    @Composable
    private fun IosTabBar(selected: Int, onSelect: (Int) -> Unit) {
        val palette = iosPalette()
        val items = listOf(
            Triple("站点", Icons.Rounded.CheckCircle, 0),
            Triple("记录", Icons.Rounded.DateRange, 1),
            Triple("设置", Icons.Rounded.Settings, 2)
        )
        Column(Modifier.background(palette.card)) {
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(palette.separator))
            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .height(54.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEach { (label, icon, index) ->
                    val tint = if (selected == index) IosColors.Blue else palette.secondary
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clickable { onSelect(index) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        IosIcon(icon, tint = tint, modifier = Modifier.size(22.dp))
                        Text(label, fontSize = 11.sp, color = tint)
                    }
                }
            }
        }
    }

    @Composable
    private fun LockScreen(onUnlock: () -> Unit) {
        val palette = iosPalette()
        Column(
            Modifier
                .fillMaxSize()
                .background(palette.background)
                .statusBarsPadding()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                Modifier
                    .size(72.dp)
                    .background(IosColors.Blue.copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                IosIcon(Icons.Rounded.Lock, tint = IosColors.Blue, modifier = Modifier.size(34.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text("签到盒已锁定", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
            Spacer(Modifier.height(8.dp))
            Text("验证指纹或面容后继续", fontSize = 14.sp, color = palette.secondary)
            Spacer(Modifier.height(28.dp))
            PrimaryButton("解锁", onClick = onUnlock)
        }
    }
}