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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.checkinbox.data.Site
import com.checkinbox.domain.RuleRepository
import com.checkinbox.engine.ActionType
import com.checkinbox.engine.LoginCheck
import com.checkinbox.engine.ResultSpec
import com.checkinbox.engine.Rule
import com.checkinbox.engine.RuleAction
import com.checkinbox.engine.RuleValidation
import com.checkinbox.engine.RuleValidator
import com.checkinbox.ui.components.ConfirmDialog
import com.checkinbox.ui.components.IosDivider
import com.checkinbox.ui.components.SectionCard
import com.checkinbox.ui.components.SectionHeader
import com.checkinbox.ui.theme.IosColors
import com.checkinbox.ui.theme.iosPalette
import kotlinx.coroutines.launch

/**
 * 规则编辑器：表单与原始 JSON 双向同步。
 * 表单改动会重新序列化成 JSON，JSON 改动会尝试反解析回表单，任何一边保存都走 RuleValidator。
 */
@Composable
fun RuleEditorScreen(site: Site, ruleRepository: RuleRepository, onBack: () -> Unit) {
    val palette = iosPalette()
    val scope = rememberCoroutineScope()

    val initialRule = remember { ruleRepository.read(site) }
    val initialRaw = remember { ruleRepository.readRaw(site) }

    var domains by remember { mutableStateOf((initialRule?.match ?: listOf(hostOf(site.url))).joinToString(", ")) }
    var selectors by remember {
        mutableStateOf(initialRule?.actions?.filter { it.type == ActionType.CLICK }?.joinToString("\n") { it.selector } ?: "")
    }
    var successWords by remember { mutableStateOf((initialRule?.result ?: ResultSpec()).success.joinToString(", ")) }
    var alreadyWords by remember { mutableStateOf((initialRule?.result ?: ResultSpec()).already.joinToString(", ")) }
    var needLoginWords by remember { mutableStateOf((initialRule?.result ?: ResultSpec()).needLogin.joinToString(", ")) }
    var loginSelectors by remember { mutableStateOf(initialRule?.loginCheck?.selectors?.joinToString("\n") ?: "") }
    var raw by remember { mutableStateOf(if (initialRaw.isBlank()) "" else initialRaw) }
    var message by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    fun buildRule(): Rule {
        val actions = selectors.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            .map { RuleAction(type = ActionType.CLICK, selector = it) }
        return Rule(
            id = initialRule?.id?.takeIf { it.isNotBlank() } ?: ("manual-" + site.id),
            source = if (initialRule?.source == Rule.SOURCE_RECORDED) Rule.SOURCE_RECORDED else Rule.SOURCE_MANUAL,
            updatedAt = System.currentTimeMillis(),
            match = domains.split(",", "\n").map { it.trim() }.filter { it.isNotEmpty() },
            loginCheck = LoginCheck(
                selectors = loginSelectors.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            ),
            actions = actions,
            result = ResultSpec(
                success = splitWords(successWords),
                already = splitWords(alreadyWords),
                needLogin = splitWords(needLoginWords)
            )
        )
    }

    fun syncFromForm() {
        raw = RuleValidator.encode(buildRule())
        errorText = null
        message = null
    }

    fun syncFromJson() {
        when (val validation = RuleValidator.validate(raw)) {
            is RuleValidation.Ok -> {
                val rule = validation.rule
                domains = rule.match.joinToString(", ")
                selectors = rule.actions.filter { it.type == ActionType.CLICK }.joinToString("\n") { it.selector }
                loginSelectors = rule.loginCheck.selectors.joinToString("\n")
                successWords = rule.result.success.joinToString(", ")
                alreadyWords = rule.result.already.joinToString(", ")
                needLoginWords = rule.result.needLogin.joinToString(", ")
                errorText = null
                message = "已从 JSON 回填表单"
            }
            is RuleValidation.Invalid -> {
                errorText = validation.errors.joinToString("\n") { it.field + "：" + it.message }
            }
        }
    }

    Column(
        Modifier.fillMaxSize().background(palette.background).statusBarsPadding()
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
            Text("规则 · " + site.name, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = palette.text)
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            SectionHeader("基本")
            SectionCard {
                Column(Modifier.padding(16.dp)) {
                    OutlinedTextField(
                        value = domains,
                        onValueChange = { domains = it; syncFromForm() },
                        label = { Text("匹配域名（逗号分隔）") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = selectors,
                        onValueChange = { selectors = it; syncFromForm() },
                        label = { Text("点击选择器（每行一个，按顺序执行）") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = loginSelectors,
                        onValueChange = { loginSelectors = it; syncFromForm() },
                        label = { Text("登录态选择器（可空，任一缺失即判定需登录）") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )
                }
            }

            SectionHeader("结果关键词")
            SectionCard {
                Column(Modifier.padding(16.dp)) {
                    WordField("成功", successWords) { successWords = it; syncFromForm() }
                    WordField("今日已签", alreadyWords) { alreadyWords = it; syncFromForm() }
                    WordField("需要登录", needLoginWords) { needLoginWords = it; syncFromForm() }
                }
            }

            SectionHeader("原始 JSON")
            SectionCard {
                Column(Modifier.padding(16.dp)) {
                    OutlinedTextField(
                        value = raw,
                        onValueChange = { raw = it; errorText = null },
                        label = { Text("规则 JSON（schema=1）") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 8,
                        textStyle = androidx.compose.ui.text.TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { syncFromForm() }) { Text("表单 → JSON", color = IosColors.Blue) }
                        TextButton(onClick = { syncFromJson() }) { Text("JSON → 表单", color = IosColors.Blue) }
                    }
                }
            }

            errorText?.let {
                Text(
                    it,
                    color = IosColors.Red,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }
            message?.let {
                Text(
                    it,
                    color = IosColors.Green,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            }

            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.weight(1f).height(46.dp)
                        .background(palette.separator.copy(alpha = 0.25f), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .clickable {
                            scope.launch {
                                val draft = buildRule()
                                raw = RuleValidator.encode(draft)
                                when (val v = ruleRepository.save(site, draft)) {
                                    is RuleValidation.Ok -> { message = "已保存"; errorText = null }
                                    is RuleValidation.Invalid -> errorText = v.errors.joinToString("\n") { it.field + "：" + it.message }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) { Text("保存表单", color = IosColors.Blue, fontSize = 16.sp) }
                Box(
                    Modifier.weight(1f).height(46.dp)
                        .background(IosColors.Blue, androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .clickable {
                            scope.launch {
                                when (val v = ruleRepository.saveRaw(site, raw)) {
                                    is RuleValidation.Ok -> { message = "已保存"; errorText = null }
                                    is RuleValidation.Invalid -> errorText = v.errors.joinToString("\n") { it.field + "：" + it.message }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) { Text("保存 JSON", color = androidx.compose.ui.graphics.Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun WordField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label + "（逗号分隔）") },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true
    )
    Spacer(Modifier.height(8.dp))
}

private fun splitWords(raw: String): List<String> =
    raw.split(",", "，").map { it.trim() }.filter { it.isNotEmpty() }
