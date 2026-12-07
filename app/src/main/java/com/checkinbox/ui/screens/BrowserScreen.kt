package com.checkinbox.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.checkinbox.data.Site
import com.checkinbox.ui.theme.IosColors
import com.checkinbox.ui.theme.iosPalette
import com.checkinbox.domain.LoginFlow.LoginField
import com.checkinbox.webview.BrowserController
import kotlinx.coroutines.launch

/**
 * 站点详情里的浏览器：登录、录制规则都在这里完成。
 * 底部一条工具栏承载"刷新 / 用 Firefox 打开 / 完成"，不做地址栏（避免误跳出签到站点）。
 */
@Composable
fun BrowserScreen(
    site: Site,
    recording: Boolean,
    onClose: (String?) -> Unit,
    onPicked: (String, String) -> Unit,
    onOpenInFirefox: (String) -> Unit,
    loginMode: Int = com.checkinbox.data.LoginType.COOKIE,
    loginName: String = "",
    password: String = "",
    onPasswordConsumed: () -> Unit = {},
    loginSpec: com.checkinbox.engine.LoginSpec? = null,
    oauthSelector: String = ""
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 渲染进程被系统回收后，这个 WebView 实例就永久报废（rendererGone 不复位）。
    // 用 generation 换一个新实例重来，比让用户看着空白页干等要好。
    var generation by remember { mutableStateOf(0) }
    val browser = remember(generation) { BrowserController(context) }
    val palette = iosPalette()
    var loadFailed by remember(generation) { mutableStateOf(false) }
    var fillError by remember(generation) { mutableStateOf(false) }
    var oauthMiss by remember(generation) { mutableStateOf(false) }
    // OAuth 授权页常跳第三方 scheme，BrowserController 会外跳。这里记录一次，提示用户回来继续。
    var externalJump by remember(generation) { mutableStateOf(false) }
    // 「完成」时如果页面看起来还是登录页，弹二次确认，避免把未登录的 Cookie 存进去。
    var confirmSave by remember(generation) { mutableStateOf(false) }
    var saving by remember(generation) { mutableStateOf(false) }

    DisposableEffect(generation) {
        browser.onExternalJump = { externalJump = true }
        if (recording) browser.installPicker { selector, text -> onPicked(selector, text) }
        onDispose { browser.destroy() }
    }

    androidx.compose.runtime.LaunchedEffect(generation) {
        val ok = browser.load(site.url)
        loadFailed = !ok
        if (ok && recording) browser.startPicker()
        // 账号密码登录：页面加载完成后按规则注入账号/密码并提交。
        // 找不到输入框时不弹错，只给一条提示，用户仍可手动登录。
        if (ok && loginMode == com.checkinbox.data.LoginType.PASSWORD && loginSpec != null) {
            val fields = listOf(
                LoginField(loginSpec.usernameSelector, loginName),
                LoginField(loginSpec.passwordSelector, password),
                LoginField(loginSpec.submitSelector, "", submit = true)
            )
            val script = com.checkinbox.domain.LoginFlow.fillScript(fields)
            if (script.startsWith("MISS:")) {
                fillError = true
            } else {
                val result = browser.eval(script)
                if (result == "OK") onPasswordConsumed()
            }
        }
        // 第三方登录：规则里记了提供商按钮就替用户点开，授权页由用户自己完成。
        // 找不到按钮不报错，只提示一句。
        if (ok && loginMode == com.checkinbox.data.LoginType.OAUTH && oauthSelector.isNotBlank()) {
            val r = browser.eval(com.checkinbox.domain.LoginFlow.clickScript(oauthSelector))
            if (r.startsWith("MISS:")) oauthMiss = true
        }
    }

    BackHandler { onClose(browser.cookiesFor(site.url)) }

    Column(Modifier.fillMaxSize().background(palette.background)) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (recording) "录制规则 · 点选签到按钮" else "登录 " + site.name,
                modifier = Modifier.weight(1f),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.text,
                maxLines = 1
            )
            IconButtonTint(Icons.Rounded.Refresh) {
                scope.launch {
                    val ok = browser.load(browser.currentUrl() ?: site.url)
                    if (ok) loadFailed = false else loadFailed = true
                }
            }
            IconButtonTint(Icons.AutoMirrored.Rounded.ExitToApp) {
                onOpenInFirefox(browser.currentUrl() ?: site.url)
            }
            IconButtonTint(Icons.Rounded.Close) { onClose(browser.cookiesFor(site.url)) }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(factory = { browser.webView }, modifier = Modifier.fillMaxSize())
            if (loadFailed) {
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(palette.card)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Text(
                        "页面没能加载。可能是网页的渲染进程被系统回收了，也可能是网络问题。",
                        fontSize = 13.sp,
                        color = palette.secondary
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(40.dp)
                                .background(IosColors.Blue, RoundedCornerShape(12.dp))
                                .clickableNoRipple { generation++ },
                            contentAlignment = Alignment.Center
                        ) { Text("重新加载", color = androidx.compose.ui.graphics.Color.White, fontSize = 15.sp) }
                    }
                }
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .background(palette.card)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Text(
                when {
                    externalJump -> "已跳转到外部应用完成授权，返回本页后点「完成」"
                    fillError -> "没找到账号输入框，请在页面里手动登录后再点「完成」"
                    oauthMiss -> "没找到第三方登录按钮，请在页面里手动点一下登录"
                    recording -> "在页面上点一下签到按钮，会自动生成选择器"
                    loginMode == com.checkinbox.data.LoginType.PASSWORD -> "账号密码已自动填入，请确认登录成功后点「完成」"
                    loginMode == com.checkinbox.data.LoginType.OAUTH -> "第三方登录完成后点「完成」，Cookie 会自动加密保存"
                    else -> "登录完成后点「完成」，Cookie 会加密保存在本机"
                },
                fontSize = 12.sp,
                color = palette.secondary
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .background(palette.separator.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                        .clickableNoRipple { onOpenInFirefox(browser.currentUrl() ?: site.url) },
                    contentAlignment = Alignment.Center
                ) { Text("用 Firefox 打开", color = IosColors.Blue, fontSize = 15.sp) }
                Box(
                    Modifier
                        .weight(1f)
                        .height(44.dp)
                        .background(IosColors.Blue, RoundedCornerShape(12.dp))
                        .clickableNoRipple {
                            if (saving) return@clickableNoRipple
                            scope.launch {
                                saving = true
                                // 完成时先看当前页面是否还像登录页：若是，先问用户确认再存。
                                val text = browser.eval(com.checkinbox.domain.LoginFlow.PAGE_TEXT)
                                if (com.checkinbox.domain.LoginFlow.detectLoginHint(text) != null) {
                                    saving = false
                                    confirmSave = true
                                } else {
                                    browser.flushCookies()
                                    saving = false
                                    onClose(browser.cookiesFor(site.url))
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) { Text("完成", color = androidx.compose.ui.graphics.Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }

    // 页面看起来还是登录页时，问用户是否仍要保存。
    if (confirmSave) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmSave = false },
            title = { Text("页面看起来还没登录", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = { Text("当前页面仍像登录页，可能是登录没有成功。仍要把现在的 Cookie 保存下来吗？", fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirmSave = false
                    scope.launch {
                        saving = true
                        browser.flushCookies()
                        saving = false
                        onClose(browser.cookiesFor(site.url))
                    }
                }) { Text("仍要保存", color = IosColors.Red, fontSize = 15.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmSave = false }) { Text("返回登录", color = IosColors.Blue, fontSize = 15.sp) }
            }
        )
    }
}

@Composable
private fun IconButtonTint(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit
) {
    TextButton(onClick = onClick, modifier = Modifier.width(44.dp)) {
        Icon(icon, contentDescription = null, tint = IosColors.Blue)
    }
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(onClick = onClick)