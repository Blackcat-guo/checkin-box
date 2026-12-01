package com.checkinbox.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.checkinbox.BuildConfig
import com.checkinbox.backup.BackupFiles
import com.checkinbox.backup.BackupService
import com.checkinbox.data.SettingsStore
import com.checkinbox.ui.components.IosDivider
import com.checkinbox.ui.components.IosRow
import com.checkinbox.ui.components.IosSwitch
import com.checkinbox.ui.components.LargeTitle
import com.checkinbox.ui.components.SectionCard
import com.checkinbox.ui.components.SectionHeader
import com.checkinbox.ui.theme.IosColors
import com.checkinbox.ui.theme.iosPalette
import com.checkinbox.webview.ProxyApplier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    settings: SettingsStore,
    backupService: BackupService,
    onOpenRuleLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val palette = iosPalette()
    val biometric by settings.observeBoolean(SettingsStore.KEY_BIOMETRIC_LOCK)
        .collectAsStateWithLifecycle(initialValue = false)
    val proxyEnabled by settings.observeBoolean(SettingsStore.KEY_PROXY_ENABLED)
        .collectAsStateWithLifecycle(initialValue = false)
    val proxySpec by settings.observeString(SettingsStore.KEY_PROXY_SPEC)
        .collectAsStateWithLifecycle(initialValue = "")
    var editingProxy by remember { mutableStateOf(false) }
    var passwordDialog by remember { mutableStateOf<BackupAction?>(null) }
    var pendingExport by remember { mutableStateOf<CharArray?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<ByteArray?>(null) }

    // 导出：先拿口令，再让用户选保存位置。
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val password = pendingExport
        pendingExport = null
        if (uri == null || password == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = runCatching {
                val blob = backupService.exportBlob(password, BuildConfig.VERSION_NAME)
                BackupFiles.write(context, uri, blob)
            }
            password.fill('\u0000')
            notice = result.fold(
                onSuccess = { "已导出备份" },
                onFailure = { "导出失败：${it.message ?: "未知错误"}" }
            )
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bytes = BackupFiles.read(context, uri).getOrElse {
                notice = "读取失败：${it.message ?: "未知错误"}"
                return@launch
            }
            // 拿到文件后再问口令，避免用户白输一次。
            pendingImport = bytes
            passwordDialog = BackupAction.Import
        }
    }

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
                    val spec = proxySpec.ifBlank { "未填写代理地址" }
                    if (ProxyApplier.isSupported()) spec else "$spec（本机 WebView 不支持代理）"
                } else {
                    "关闭时直连；开启后代理失败不会偷偷直连"
                },
                trailing = {
                    IosSwitch(proxyEnabled) { enabled ->
                        scope.launch {
                            settings.putBoolean(SettingsStore.KEY_PROXY_ENABLED, enabled)
                            ProxyApplier.apply(enabled, proxySpec) { ok ->
                                if (enabled && !ok) notice = "代理未生效：请检查地址，或本机 WebView 不支持代理"
                            }
                        }
                        if (enabled && proxySpec.isBlank()) editingProxy = true
                    }
                },
                onClick = { editingProxy = true }
            )
        }

        SectionHeader("备份")
        SectionCard {
            IosRow(
                title = "导出备份",
                subtitle = "站点、规则与登录态打包成 .cbox，用口令加密",
                onClick = { passwordDialog = BackupAction.Export }
            )
            IosDivider()
            IosRow(
                title = "导入备份",
                subtitle = "同网址站点会合并，不会重复建站",
                onClick = { importLauncher.launch(arrayOf("*/*")) }
            )
        }

        SectionHeader("规则")
        SectionCard {
            IosRow(
                title = "规则库",
                subtitle = "查看/编辑每条规则，导入导出，整包备份",
                onClick = onOpenRuleLibrary,
                trailing = { Text("›", fontSize = 20.sp, color = palette.secondary) }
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
                    if (proxyEnabled) {
                        ProxyApplier.apply(true, value) { ok ->
                            if (!ok) notice = "代理未生效：请检查地址"
                        }
                    }
                }
            }
        )
    }

    passwordDialog?.let { action ->
        PasswordDialog(
            title = if (action == BackupAction.Export) "设置备份口令" else "输入备份口令",
            hint = if (action == BackupAction.Export) "口令用于加密备份，忘记就无法恢复" else "导入需要与导出时相同的口令",
            onDismiss = { passwordDialog = null; pendingImport = null },
            onConfirm = { password ->
                passwordDialog = null
                when (action) {
                    BackupAction.Export -> {
                        pendingExport = password
                        exportLauncher.launch(BackupFiles.suggestedName())
                    }
                    BackupAction.Import -> {
                        val bytes = pendingImport
                        pendingImport = null
                        if (bytes == null) return@PasswordDialog
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                runCatching { backupService.importBlob(bytes, password) }
                            }
                            password.fill('\u0000')
                            notice = result.fold(
                                onSuccess = { "导入完成：${it.summary()}" },
                                onFailure = { "导入失败：${it.message ?: "口令错误或文件损坏"}" }
                            )
                        }
                    }
                }
            }
        )
    }

    notice?.let { message ->
        NoticeDialog(message) { notice = null }
    }
}

private enum class BackupAction { Export, Import }

@Composable
private fun PasswordDialog(
    title: String,
    hint: String,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit
) {
    var value by remember { mutableStateOf("") }
    val palette = iosPalette()
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(palette.card, RoundedCornerShape(16.dp))
                .padding(20.dp)
        ) {
            Text(title, fontSize = 20.sp, color = palette.text)
            Spacer(Modifier.height(8.dp))
            Text(hint, fontSize = 12.sp, color = palette.secondary)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text("至少 8 位") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消", color = IosColors.Blue) }
                TextButton(
                    enabled = value.length >= 8,
                    onClick = { onConfirm(value.toCharArray()) }
                ) {
                    Text("确定", color = if (value.length >= 8) IosColors.Blue else IosColors.Gray)
                }
            }
        }
    }
}

@Composable
private fun NoticeDialog(message: String, onDismiss: () -> Unit) {
    val palette = iosPalette()
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(palette.card, RoundedCornerShape(16.dp))
                .padding(20.dp)
        ) {
            Text("提示", fontSize = 20.sp, color = palette.text)
            Spacer(Modifier.height(8.dp))
            Text(message, fontSize = 14.sp, color = palette.secondary)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("好", color = IosColors.Blue) }
            }
        }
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("取消", color = IosColors.Blue) }
                TextButton(onClick = { onConfirm(value.trim()) }) {
                    Text("保存", color = IosColors.Blue)
                }
            }
        }
    }
}
