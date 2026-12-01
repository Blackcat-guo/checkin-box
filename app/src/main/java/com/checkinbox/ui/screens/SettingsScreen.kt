package com.checkinbox.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.checkinbox.BuildConfig
import com.checkinbox.data.SettingsStore
import com.checkinbox.ui.components.IosDivider
import com.checkinbox.ui.components.IosRow
import com.checkinbox.ui.components.IosSwitch
import com.checkinbox.ui.components.LargeTitle
import com.checkinbox.ui.components.SectionCard
import com.checkinbox.ui.components.SectionHeader
import com.checkinbox.ui.theme.IosColors
import com.checkinbox.ui.theme.iosPalette
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(settings: SettingsStore, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val palette = iosPalette()
    val biometric by settings.observeBoolean(SettingsStore.KEY_BIOMETRIC_LOCK)
        .collectAsStateWithLifecycle(initialValue = false)
    val proxyEnabled by settings.observeBoolean(SettingsStore.KEY_PROXY_ENABLED)
        .collectAsStateWithLifecycle(initialValue = false)
    val proxySpec by settings.observeString(SettingsStore.KEY_PROXY_SPEC)
        .collectAsStateWithLifecycle(initialValue = "")
    var editingProxy by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())) {
        LargeTitle("设置")

        SectionHeader("安全")
        SectionCard {
            IosRow(
                title = "生物识别锁定",
                subtitle = "开启后启动与回前台需要指纹/面容解锁",
                trailing = {
                    IosSwitch(biometric) { enabled ->
                        scope.launch { settings.putBoolean(SettingsStore.KEY_BIOMETRIC_LOCK, enabled) }
                    }
                }
            )
        }

        SectionHeader("网络")
        SectionCard {
            IosRow(
                title = "使用代理",
                subtitle = if (proxyEnabled) {
                    proxySpec.ifBlank { "未填写代理地址" }
                } else {
                    "关闭时直连；开启后代理失败不会偷偷直连"
                },
                trailing = {
                    IosSwitch(proxyEnabled) { enabled ->
                        scope.launch { settings.putBoolean(SettingsStore.KEY_PROXY_ENABLED, enabled) }
                        if (enabled && proxySpec.isBlank()) editingProxy = true
                    }
                },
                onClick = { editingProxy = true }
            )
        }

        SectionHeader("规则")
        SectionCard {
            IosRow(
                title = "规则库",
                subtitle = "录制、手写、粘贴 JSON 三种方式给任意站点建规则（R2 开放）",
                trailing = { Text("即将开放", fontSize = 13.sp, color = palette.secondary) }
            )
        }

        SectionHeader("关于")
        SectionCard {
            IosRow(title = "版本", trailing = {
                Text(BuildConfig.VERSION_NAME, fontSize = 15.sp, color = palette.secondary)
            })
            IosDivider()
            IosRow(
                title = "隐私",
                subtitle = "Cookie 只在本机以 Keystore 密钥加密保存；不接入任何第三方 SDK，不上传日志。"
            )
        }

        Spacer(Modifier.height(28.dp))
    }

    if (editingProxy) {
        ProxyDialog(
            initial = proxySpec,
            onDismiss = { editingProxy = false },
            onConfirm = { value ->
                scope.launch {
                    settings.putString(SettingsStore.KEY_PROXY_SPEC, value)
                    editingProxy = false
                }
            }
        )
    }
}

@Composable
private fun ProxyDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    val palette = iosPalette()
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(palette.card, RoundedCornerShape(16.dp))
                .padding(20.dp)
        ) {
            Text("代理地址", fontSize = 20.sp, color = palette.text)
            Spacer(Modifier.height(8.dp))
            Text(
                "支持 http://host:port 与 socks5://host:port，可带 user:pass@",
                fontSize = 12.sp,
                color = palette.secondary
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text("例如 127.0.0.1:7890") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            androidx.compose.foundation.layout.Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End
            ) {
                TextButton(onClick = onDismiss) { Text("取消", color = IosColors.Blue) }
                TextButton(onClick = { onConfirm(value.trim()) }) {
                    Text("保存", color = IosColors.Blue)
                }
            }
        }
    }
}
