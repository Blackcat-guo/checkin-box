package com.checkinbox.engine

/**
 * 从录制时抓到的元素信息生成稳定选择器。
 * 优先级：id > data-testid > 稳定 class（1~2 个）> 标签 + class > nth-of-type 兜底。
 */
object SelectorFactory {

    data class ElementInfo(
        val tag: String,
        val id: String = "",
        val testId: String = "",
        val classes: List<String> = emptyList(),
        val attributes: Map<String, String> = emptyMap(),
        val index: Int = 0
    )

    private val unstableClass = Regex("^(css-|sc-|jsx-|_|[a-zA-Z0-9]{1,2}\\d|[a-f0-9]{6,})")
    private val safeIdent = Regex("^[A-Za-z_][A-Za-z0-9_-]*$")

    fun build(element: ElementInfo): String {
        val tag = element.tag.lowercase().ifBlank { "div" }
        if (safeIdent.matches(element.id)) return "#" + element.id
        if (element.testId.isNotBlank()) return "[data-testid=\"" + element.testId + "\"]"
        element.attributes["data-test"]?.takeIf { it.isNotBlank() }?.let {
            return "[data-test=\"" + it + "\"]"
        }
        val stable = element.classes
            .filter { it.isNotBlank() && safeIdent.matches(it) && !unstableClass.containsMatchIn(it) }
            .distinct()
            .take(2)
        if (stable.isNotEmpty()) return tag + stable.joinToString("") { "." + it }
        return tag + ":nth-of-type(" + (element.index + 1) + ")"
    }

    fun isSafe(selector: String): Boolean {
        val trimmed = selector.trim()
        if (trimmed.isEmpty() || trimmed.length > 400) return false
        return !trimmed.contains("<") && !trimmed.contains("javascript:", true)
    }
}
