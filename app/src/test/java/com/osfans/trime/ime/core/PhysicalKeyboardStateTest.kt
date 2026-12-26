/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhysicalKeyboardStateTest {
    private val keyboard = KeyboardDevice(false, true, true, true)
    private val mouse = KeyboardDevice(false, false, false, true)
    private val virtual = KeyboardDevice(true, true, true, false)
    private val mediaKeys = KeyboardDevice(false, false, true, true)
    private val internalKeyboard = KeyboardDevice(false, true, true, false)

    @Test
    fun `bluetooth or USB attach and detach without rotating`() {
        val state = PhysicalKeyboardState()
        assertEquals(false, state.update(emptyList(), false))
        assertEquals(true, state.update(listOf(keyboard), false))
        assertNull(state.update(listOf(keyboard), false))
        assertEquals(false, state.update(emptyList(), false))
        assertNull(state.update(emptyList(), false))
    }

    @Test
    fun `mouse virtual keyboard and media keys do not hide soft keyboard`() {
        val state = PhysicalKeyboardState()
        assertEquals(false, state.update(listOf(mouse, virtual, mediaKeys), false))
        assertNull(state.update(emptyList(), false))
    }

    @Test
    fun `only last typing keyboard disconnect restores soft keyboard`() {
        val state = PhysicalKeyboardState()
        assertEquals(true, state.update(listOf(keyboard, keyboard), false))
        assertNull(state.update(listOf(keyboard), false))
        assertEquals(false, state.update(listOf(mouse), false))
    }

    @Test
    fun `magnetic internal keyboard can become hidden without removing its ID`() {
        val state = PhysicalKeyboardState()
        assertEquals(false, state.update(listOf(internalKeyboard), true))
        assertEquals(true, state.update(listOf(internalKeyboard), false))
        assertEquals(false, state.update(listOf(internalKeyboard), true))
    }

    @Test
    fun `external keyboard ignores internal hidden state`() {
        val state = PhysicalKeyboardState()
        assertEquals(true, state.update(listOf(keyboard), true))
        assertNull(state.update(listOf(keyboard), false))
        assertEquals(false, state.update(emptyList(), true))
    }

    @Test
    fun `initial connection present then disconnect and reconnect`() {
        val state = PhysicalKeyboardState()
        assertEquals(true, state.update(listOf(keyboard), false))
        assertEquals(false, state.update(emptyList(), false))
        assertEquals(true, state.update(listOf(keyboard), false))
    }

    @Test
    fun `an alphabetic device without keyboard source is ignored`() {
        val state = PhysicalKeyboardState()
        assertEquals(false, state.update(listOf(KeyboardDevice(false, true, false, true)), false))
    }

    @Test
    fun `connection alone preserves the virtual keyboard until physical typing starts`() {
        assertEquals(true, virtualKeyboardAfterPhysicalEvent(true, PhysicalKeyboardEvent.CONNECTED))
        assertEquals(false, virtualKeyboardAfterPhysicalEvent(false, PhysicalKeyboardEvent.CONNECTED))
        assertEquals(false, virtualKeyboardAfterPhysicalEvent(true, PhysicalKeyboardEvent.TYPING))
    }

    @Test
    fun `detaching after typing restores the virtual keyboard in the same editor`() {
        val state = PhysicalKeyboardState()
        var virtualKeyboard = true
        assertEquals(true, state.update(listOf(keyboard), false))
        virtualKeyboard = virtualKeyboardAfterPhysicalEvent(virtualKeyboard, PhysicalKeyboardEvent.CONNECTED)
        assertEquals(true, virtualKeyboard)
        virtualKeyboard = virtualKeyboardAfterPhysicalEvent(virtualKeyboard, PhysicalKeyboardEvent.TYPING)
        assertEquals(false, virtualKeyboard)
        assertEquals(false, state.update(emptyList(), false))
        assertEquals(true, virtualKeyboardAfterPhysicalEvent(virtualKeyboard, PhysicalKeyboardEvent.DISCONNECTED))
    }

    @Test
    fun `repeated detach and ordinary touch-only phone leave the virtual keyboard available`() {
        assertEquals(true, virtualKeyboardAfterPhysicalEvent(false, PhysicalKeyboardEvent.DISCONNECTED))
        assertEquals(true, virtualKeyboardAfterPhysicalEvent(true, PhysicalKeyboardEvent.DISCONNECTED))
        val state = PhysicalKeyboardState()
        assertEquals(false, state.update(emptyList(), false))
        assertNull(state.update(listOf(mouse, virtual, mediaKeys), false))
    }
}
