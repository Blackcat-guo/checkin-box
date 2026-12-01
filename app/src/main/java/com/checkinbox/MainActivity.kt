package com.checkinbox

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.checkinbox.data.SettingsStore
import com.checkinbox.ui.components.PrimaryButton
import com.checkinbox.ui.screens.LogsScreen
import com.checkinbox.ui.screens.SiteDetailScreen
import com.checkinbox.ui.screens.SettingsScreen
import com.checkinbox.ui.screens.SitesScreen
import com.checkinbox.ui.theme.CheckinBoxTheme
import com.checkinbox.ui.theme.IosColors
import com.checkinbox.ui.theme.iosPalette
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private lateinit var app: CheckinBoxApp
    private val locked = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        app = application as CheckinBoxApp

        // 生物识别默认关：只有用户在设置里打开、且设备可用时才上锁。
        lifecycleScope.launch {
            val enabled = app.settings.getBoolean(SettingsStore.KEY_BIOMETRIC_LOCK)
            val canAuth = BiometricManager.from(this@MainActivity)
                .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
                BiometricManager.BIOMETRIC_SUCCESS
            locked.value = enabled && canAuth
        }

        setContent {
            CheckinBoxTheme {
                val isLocked by locked
                if (isLocked) {
                    LockScreen(onUnlock = { requestUnlock() })
                } else {
                    MainTabs(app)
                }
            }
        }
    }

    private fun requestUnlock() {
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    locked.value = false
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
        } catch (_: Exception) {
            // 指纹弹不出来时不把用户锁在门外。
            locked.value = false
        }
    }
}

@Composable
private fun MainTabs(app: CheckinBoxApp) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // -1 表示不在详情页；用 Long 哨兵值是为了能直接进 rememberSaveable。
    var detailSiteId by rememberSaveable { mutableLongStateOf(-1L) }
    val palette = iosPalette()

    if (detailSiteId >= 0L) {
        BackHandler { detailSiteId = -1L }
        SiteDetailScreen(
            siteId = detailSiteId,
            siteDao = app.db.siteDao(),
            accountDao = app.db.accountDao(),
            logDao = app.db.logDao(),
            ruleRepository = app.ruleRepository,
            cookieCipher = app.cookieCipher,
            onBack = { detailSiteId = -1L }
        )
        return
    }

    Scaffold(
        containerColor = palette.background,
        bottomBar = { IosTabBar(tab) { tab = it } }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                0 -> SitesScreen(app.db.siteDao(), onOpenSite = { detailSiteId = it })
                1 -> LogsScreen(app.db.logDao(), app.db.siteDao())
                else -> SettingsScreen(app.settings)
            }
        }
    }
}

@Composable
private fun IosTabBar(selected: Int, onSelect: (Int) -> Unit) {
    val palette = iosPalette()
    val items = listOf(
        Triple("站点", Icons.Rounded.CheckCircle, 0),
        Triple("记录", Icons.Rounded.History, 1),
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
                    Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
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
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = IosColors.Blue, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text("签到盒已锁定", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
        Spacer(Modifier.height(8.dp))
        Text("验证指纹或面容后继续", fontSize = 14.sp, color = palette.secondary)
        Spacer(Modifier.height(28.dp))
        PrimaryButton("解锁", onClick = onUnlock)
    }
}