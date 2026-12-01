package com.checkinbox.domain

import com.checkinbox.engine.Rule
import com.checkinbox.engine.RuleValidation
import com.checkinbox.engine.RuleValidator
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 规则的"整包"格式，用于导出/导入多条规则：
 * `{"schema":1,"exportedAt":...,"rules":[...]}`。
 * 单条规则就是一条 [Rule] 的 JSON；这里两者都兼容。
 */
object RuleBundle {

    const val SCHEMA = 1

    /** 解包结果：能用的规则 + 被拒绝的条目（带原因）。 */
    data class Decoded(val rules: List<Rule>, val errors: List<String>)

    /** 与 RuleValidator 保持一致：规则里出现这些键就拒绝（Cookie 属于账号，不属于规则）。 */
    private val forbiddenKeys = listOf("cookie", "cookies", "token", "authorization", "password", "passwd")

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(rules: List<Rule>): String {
        val body = json.encodeToString(ListSerializer(Rule.serializer()), rules)
        return "{\n  \"schema\": " + SCHEMA + ",\n  \"rules\": " + body + "\n}"
    }

    /** 空包、坏 JSON、校验不过的条目都记进 errors，不影响其它条目。 */
    fun decode(raw: String): Decoded {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return Decoded(emptyList(), listOf("内容为空"))
        val element = runCatching { json.parseToJsonElement(trimmed) }.getOrNull()
            ?: return Decoded(emptyList(), listOf("不是合法的 JSON"))
        val array = runCatching {
            when {
                element is kotlinx.serialization.json.JsonArray -> element
                element.jsonObject.containsKey("rules") -> element.jsonObject["rules"]!!.jsonArray
                // 单条规则也接受：粘贴一条 Rule 就能导入。
                else -> kotlinx.serialization.json.JsonArray(listOf(element))
            }
        }.getOrNull() ?: return Decoded(emptyList(), listOf("既不是规则，也不是规则包"))

        val rules = mutableListOf<Rule>()
        val errors = mutableListOf<String>()
        array.forEachIndexed { index, item ->
            val lowered = item.toString().lowercase()
            val forbidden = forbiddenKeys.firstOrNull { lowered.contains("\"" + it + "\"") }
            if (forbidden != null) {
                errors += "第 " + (index + 1) + " 条：不允许包含 " + forbidden
                return@forEachIndexed
            }
            val parsed = runCatching {
                json.decodeFromJsonElement(Rule.serializer(), item)
            }.getOrNull()
            if (parsed == null) {
                errors += "第 " + (index + 1) + " 条：结构不合法"
                return@forEachIndexed
            }
            when (val checked = RuleValidator.validate(parsed)) {
                is RuleValidation.Ok -> rules += checked.rule
                is RuleValidation.Invalid -> {
                    val first = checked.errors.first()
                    errors += "第 " + (index + 1) + " 条：" + first.field + " " + first.message
                }
            }
        }
        if (rules.isEmpty() && errors.isEmpty()) errors += "没有任何规则"
        return Decoded(rules, errors)
    }

    /** 规则里第一个域名，用于找归属站点或新建站点。 */
    fun primaryDomain(rule: Rule): String =
        rule.match.firstOrNull()?.trim()?.lowercase().orEmpty()

    /** 单条规则的 JSON（复制/分享用）。 */
    fun encodeOne(rule: Rule): String = json.encodeToString(Rule.serializer(), rule)

    /** 解析单条规则；兼容整包。 */
    fun decodeOne(raw: String): Rule? = decode(raw).rules.firstOrNull()

    fun displayName(rule: Rule): String {
        val domain = primaryDomain(rule)
        return if (domain.isBlank()) rule.id else domain.removePrefix("www.")
    }

    fun exportedAt(now: Long): String = now.toString()

    fun schemaOf(raw: String): Int? = runCatching {
        json.parseToJsonElement(raw).jsonObject["schema"]?.jsonPrimitive?.content?.toInt()
    }.getOrNull()
}