// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.ime.keyboard

/** Transforms only the unconfirmed suffix supplied by the native engine. */
internal class QiuSpelling(syllables: List<String>) {
    companion object {
        val groups = listOf("", "", "abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz")
        val pairs = listOf("（）", "《》", "【】")
        val english = ",.;:?!'\"@".map { it.toString() }
        fun code(s: String): String = buildString {
            for (ch in s) {
                val i = groups.indexOfFirst { it.contains(ch) }
                append(if (i < 0) ch else '0' + i)
            }
        }
    }

    private val syllablesByCode = syllables.filter { it.length > 1 }.groupBy(::code)
    private val orders = mapOf(
        "426" to listOf("hao", "gao", "gan", "han", "ha", "ga"),
        "9426" to listOf("xian", "xi", "xiao", "zhan", "zhao", "xia", "zha", "yi"),
        "9264" to listOf("wang", "yang", "zang"),
        "5426" to listOf("jian", "jiao", "lian", "liao", "jia", "lia", "ji", "li"),
        "26" to listOf("an", "ao", "bo", "a"),
    )
    data class Option(val label: String, val raw: String, val selected: Boolean)

    fun options(raw: String): List<Option> {
        if (raw.isEmpty() || raw.endsWith("'")) return emptyList()
        val idx = raw.indexOfFirst { it in '2'..'9' }.let {
            if (it == -1) raw.lastIndexOf('\'') + 1 else it
        }
        val head = raw.take(idx)
        val tail = raw.drop(idx)
        val part = tail.substringBefore('\'')
        val digits = code(part)
        if (digits.isEmpty() || digits.any { it !in '2'..'9' }) return emptyList()
        val choices = linkedSetOf<String>()
        val priority = orders[digits] ?: if (digits.startsWith("426")) orders["426"] else null
        priority?.filterTo(choices) { digits.startsWith(code(it)) }
        for (size in minOf(6, digits.length) downTo 2) {
            syllablesByCode[digits.take(size)]?.let { choices.addAll(it) }
        }
        for (ch in groups[digits.first().digitToInt()]) choices.add(ch.toString())
        return choices.map { py ->
            val rest = digits.drop(py.length) + tail.drop(part.length)
            val next = head + py + (if (rest.isEmpty() || rest.startsWith("'")) "" else "'") + rest
            Option(py, if (next == raw) head + digits + tail.drop(part.length) else next, next == raw)
        }
    }

    fun appendDigit(raw: String, digit: Char): String {
        val last = raw.substringAfterLast('\'')
        return if (last.isNotEmpty() && last.last() in 'a'..'z') "$raw'$digit" else raw + digit
    }
}
