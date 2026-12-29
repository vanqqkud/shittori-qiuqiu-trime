// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.ime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QiuSpellingTest {
    private val parser = QiuSpelling(listOf("hao", "gao", "xi", "zhan", "ao", "an", "xian", "wang", "yang", "zhong"))
    private fun pin(raw: String, label: String) = parser.options(raw).first { it.label == label }.raw
    @Test fun partialSelection() = assertEquals("hao'3", pin("4263", "hao"))
    @Test fun disambiguate() = assertEquals(listOf("d","e","f"), parser.options("3").map { it.label })
    @Test fun chooseLetter() = assertEquals("hao'd", pin("hao'3", "d"))
    @Test fun reviseLetter() = assertEquals("hao'e", pin("hao'd", "e"))
    @Test fun unpin() = assertEquals("hao'3", pin("hao'd", "d"))
    @Test fun chooseXiAn() = assertEquals("xi'an", pin(pin("9426", "xi"), "an"))
    @Test fun chooseXiAo() = assertEquals("xi'ao", pin("xi'an", "ao"))
    @Test fun wangFirst() = assertEquals("wang", parser.options("9264").first().label)
    @Test fun preservesSeparator() = assertEquals("hao'3", pin("426'3", "hao"))
    @Test fun furtherInput() = assertEquals("hao'3", parser.appendDigit("hao", '3'))
    @Test fun arbitrarySyllable() = assertEquals("zhong", pin("94664", "zhong"))
    @Test fun noInput() = assertTrue(parser.options("").isEmpty())
    @Test fun englishHasNine() = assertEquals(",.;:?!'\"@", QiuSpelling.english.joinToString(""))
    @Test fun pairedKeys() = assertEquals("（）《》【】", QiuSpelling.pairs.joinToString(""))
}
