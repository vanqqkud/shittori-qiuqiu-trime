/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QiuqiuKeyboardLayoutTest {
    private val dual = QIUQIU_DUAL_SCHEMA
    private val legacy = "shittori_t9"

    @Test
    fun `old locked nine grid cannot leak into the dual scheme`() {
        val memory = KeyboardLayoutMemory()
        memory.onAttached(legacy, legacy, true)
        assertEquals(dual, memory.normalEditorLayout(dual, legacy, true, dual))
        assertEquals("", memory.lastLockFor(dual))
    }

    @Test
    fun `dual returns to dual after ordinary editor restarts and commit focus updates`() {
        val memory = KeyboardLayoutMemory()
        memory.onAttached(legacy, legacy, true)
        memory.onAttached(dual, dual, false)
        repeat(10) {
            assertEquals(dual, memory.normalEditorLayout(dual, dual, false, dual))
        }
    }

    @Test
    fun `even if a late callback attaches legacy while schema already dual normal editor rejects it`() {
        val memory = KeyboardLayoutMemory()
        memory.onAttached(dual, legacy, true)
        assertEquals("", memory.lastLockFor(dual))
        assertEquals(dual, memory.normalEditorLayout(dual, legacy, true, dual))
    }

    @Test
    fun `cold start with no cached schema selects real default once it arrives`() {
        val memory = KeyboardLayoutMemory()
        memory.onAttached("", "default", false)
        assertEquals(dual, memory.normalEditorLayout(dual, "default", false, dual))
    }

    @Test
    fun `same schema intentionally locked compatible layout survives editor restart`() {
        val memory = KeyboardLayoutMemory()
        memory.onAttached("rime_ice", "rime_ice_touch", true)
        assertEquals("rime_ice_touch", memory.normalEditorLayout("rime_ice", "rime_ice_touch", true, "rime_ice"))
    }

    @Test
    fun `temporary number symbol or english layouts return to the dual default`() {
        val memory = KeyboardLayoutMemory()
        memory.onAttached(legacy, legacy, true)
        memory.onAttached(dual, dual, false)
        for (layout in listOf("number", "symbols", "english")) {
            memory.onAttached(dual, layout, false)
            assertEquals(dual, memory.normalEditorLayout(dual, layout, false, dual))
        }
    }

    @Test
    fun `legacy standalone scheme still remembers its own nine grid`() {
        val memory = KeyboardLayoutMemory()
        memory.onAttached(legacy, legacy, true)
        memory.onAttached(legacy, "number", false)
        assertEquals(legacy, memory.normalEditorLayout(legacy, "number", false, legacy))
        assertEquals(legacy, memory.lastLockFor(legacy))
    }

    @Test
    fun `every legacy letter group short tap becomes its corresponding private dual function key`() {
        for (digit in 2..9) {
            assertEquals(digit, dualT9FunctionDigit(dual, legacyT9Digit("T9_$digit", digit)))
        }
    }

    @Test
    fun `real number keys long press physical events and private keys are not remapped`() {
        for (digit in 2..9) {
            for (token in listOf("$digit", "Digit$digit", "PadDual_T9_$digit", null)) {
                assertNull(dualT9FunctionDigit(dual, legacyT9Digit(token, digit)))
            }
        }
        assertNull(legacyT9Digit("T9_1", 1))
        assertNull(legacyT9Digit("T9_6", 9))
        assertNull(legacyT9Digit("T9_6", null))
    }

    @Test
    fun `same legacy T9 token is not remapped for any other scheme`() {
        for (schema in listOf(legacy, "rime_ice", "", ".default")) {
            assertNull(dualT9FunctionDigit(schema, legacyT9Digit("T9_6", 6)))
        }
    }

    @Test
    fun `renamed schema keeps the expected stable ID`() {
        assertEquals("rime_qiuqiu", dual)
        assertEquals(6, dualT9FunctionDigit(dual, legacyT9Digit("T9_6", 6)))
    }

    @Test
    fun `previous dual schema remains protected during migration`() {
        val previous = QIUQIU_LEGACY_DUAL_SCHEMA
        assertEquals("shittori_pad_dual", previous)
        val memory = KeyboardLayoutMemory()
        memory.onAttached(previous, legacy, true)
        assertEquals("", memory.lastLockFor(previous))
        assertEquals(previous, memory.normalEditorLayout(previous, legacy, true, previous))
        for (digit in 2..9) {
            assertEquals(digit, dualT9FunctionDigit(previous, legacyT9Digit("T9_$digit", digit)))
        }
    }

    @Test
    fun `renamed schema does not inherit old locked layout when switching`() {
        val previous = QIUQIU_LEGACY_DUAL_SCHEMA
        val memory = KeyboardLayoutMemory()
        memory.onAttached(previous, previous, true)
        assertEquals(dual, memory.normalEditorLayout(dual, previous, true, dual))
        assertEquals("", memory.lastLockFor(dual))
        memory.onAttached(dual, dual, false)
        assertEquals(dual, memory.normalEditorLayout(dual, "number", false, dual))
    }

    @Test
    fun `migration aliases preserve explicit numeric actions`() {
        for (schema in listOf(dual, QIUQIU_LEGACY_DUAL_SCHEMA)) {
            for (digit in 2..9) {
                for (token in listOf("$digit", "Digit$digit", "PadDual_T9_$digit", null)) {
                    assertNull(dualT9FunctionDigit(schema, legacyT9Digit(token, digit)))
                }
            }
        }
    }
}
