// SPDX-License-Identifier: GPL-3.0-or-later
package com.osfans.trime.ime.symbol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickPunctuationTest {
    @Test fun categoryOrderIsPreserved() {
        assertEquals(listOf("，", "。", "“", "”", "《", "》", "@"),
            quickPunctuationItems(listOf("，", "。", "“", "”", "《", "》"), listOf("，", "@")))
    }

    @Test fun keepsLegacySymbols() {
        val old = listOf("；", "…", "（", "）", "@", "#", "%", "&", "+", "-", "=", "/")
        assertTrue(quickPunctuationItems(listOf("，", "。"), old).containsAll(old))
    }

    @Test fun retainsMultiCharacterPunctuation() {
        assertEquals(listOf("……", "——", "···"), quickPunctuationItems(listOf("……", "——", "···"), listOf("……")))
    }

    @Test fun ignoresEmptyEntries() {
        assertEquals(listOf("！"), quickPunctuationItems(listOf("", "！"), listOf("", "！")))
    }

    @Test fun englishRemainsIndependent() {
        val ascii = listOf(",", ".", "?", "!", "'", "\"", "(", ")", "{", "}", "\\")
        assertEquals(ascii, quickPunctuationItems(ascii, emptyList()))
    }

    @Test fun inputsRemainUnchanged() {
        val category = mutableListOf("，", "。")
        val legacy = mutableListOf("。", "；")
        quickPunctuationItems(category, legacy)
        assertEquals(listOf("，", "。"), category)
        assertEquals(listOf("。", "；"), legacy)
    }
}
