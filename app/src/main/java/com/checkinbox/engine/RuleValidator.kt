package com.checkinbox.engine

import kotlinx.serialization.json.Json

data class FieldError(val field: String, val message: String)

sealed interface RuleValidation {
    data class Ok(val rule: Rule) : RuleValidation
    data class Invalid(val errors: List<FieldError>) : RuleValidation
}

/**
 * 规则入库前的唯一校验口。三种录入方式（录制 / 表单 / 原始 JSON）都必须过这里。
 */
object RuleValidator {
    private val strict = Json {
        ignoreUnknownKeys = false
        isLenient = false
        explicitNulls = false
    }

    private val pretty = Json { prettyPrint = true }

    private val domainRegex = Regex("^[a-zA-Z0-9]([a-zA-Z0-9-]*[a-zA-Z0-9])?(\\.[a-zA-Z0-9]([a-zA-Z0-9-]*[a-zA-Z0-9])?)+$")
    private val forbiddenKeys = listOf("cookie", "cookies", "token", "authorization", "password", "passwd")

    fun validate(raw: String): RuleValidation {
        if (raw.isBlank()) return invalid("json", "规则内容为空")
        val lower = raw.lowercase()
        forbiddenKeys.firstOrNull { lower.contains("\"\"" + "\"") }?.let { }
        forbiddenKeys.firstOrNull { lower.contains("\"" + it + "\"") }?.let {
            return invalid("json", "规则里不允许保存 " + it + "，请把它留在账号设置里")
        }
        val rule = try {
            strict.decodeFromString(Rule.serializer(), raw)
        } catch (e: Exception) {
            val detail = e.message?.take(120) ?: "格式错误"
            return invalid("json", "JSON 解析失败：" + detail)
        }
        return validate(rule)
    }

    fun validate(rule: Rule): RuleValidation {
        val errors = mutableListOf<FieldError>()
        if (rule.schema != Rule.SCHEMA) {
            errors += FieldError("schema", "只支持 schema=1，当前为 " + rule.schema)
        }
        if (rule.match.isEmpty()) {
            errors += FieldError("match", "至少要填一个域名，例如 glados.cloud")
        }
        rule.match.forEachIndexed { index, domain ->
            val clean = domain.trim().removePrefix("*.").removePrefix("www.")
            if (!domainRegex.matches(clean)) {
                errors += FieldError("match[" + index + "]", "域名格式不对：" + domain)
            }
        }
        if (rule.actions.isEmpty()) {
            errors += FieldError("actions", "至少要有一个动作，否则规则无事可做")
        }
        rule.actions.forEachIndexed { index, action ->
            when (action.type) {
                ActionType.CLICK, ActionType.READ_TEXT -> {
                    if (action.selector.isBlank()) {
                        errors += FieldError("actions[" + index + "].selector", "该动作需要选择器")
                    }
                }
                ActionType.INPUT -> {
                    if (action.selector.isBlank()) {
                        errors += FieldError("actions[" + index + "].selector", "输入动作需要选择器")
                    }
                }
                ActionType.WAIT -> {
                    if (action.ms !in 0..60_000) {
                        errors += FieldError("actions[" + index + "].ms", "等待时长需在 0~60000 毫秒")
                    }
                }
                ActionType.SCROLL -> Unit
            }
            if (action.selector.length > 400) {
                errors += FieldError("actions[" + index + "].selector", "选择器过长（>400 字符）")
            }
        }
        if (rule.timeoutMs !in 1_000..120_000) {
            errors += FieldError("timeoutMs", "超时需在 1000~120000 毫秒")
        }
        if (rule.source !in Rule.SOURCES) {
            errors += FieldError("source", "来源只能是 " + Rule.SOURCES.joinToString("/"))
        }
        if (errors.isNotEmpty()) return RuleValidation.Invalid(errors)
        return RuleValidation.Ok(rule)
    }

    fun encode(rule: Rule): String = pretty.encodeToString(Rule.serializer(), rule)

    private fun invalid(field: String, message: String) =
        RuleValidation.Invalid(listOf(FieldError(field, message)))
}
