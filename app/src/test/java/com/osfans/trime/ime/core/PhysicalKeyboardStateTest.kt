/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.core

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe

class PhysicalKeyboardStateTest :
    StringSpec({
        val keyboard = KeyboardDevice(false, true, true, true)
        val mouse = KeyboardDevice(false, false, false, true)
        val virtual = KeyboardDevice(true, true, true, false)
        val mediaKeys = KeyboardDevice(false, false, true, true)
        val internalKeyboard = KeyboardDevice(false, true, true, false)

        "bluetooth or USB attach and detach without rotating" {
            val state = PhysicalKeyboardState()
            state.update(emptyList(), false) shouldBe false
            state.update(listOf(keyboard), false) shouldBe true
            state.update(listOf(keyboard), false) shouldBe null
            state.update(emptyList(), false) shouldBe false
            state.update(emptyList(), false) shouldBe null
        }

        "mouse virtual keyboard and media keys do not hide soft keyboard" {
            val state = PhysicalKeyboardState()
            state.update(listOf(mouse, virtual, mediaKeys), false) shouldBe false
            state.update(emptyList(), false) shouldBe null
        }

        "only last typing keyboard disconnect restores soft keyboard" {
            val state = PhysicalKeyboardState()
            state.update(listOf(keyboard, keyboard), false) shouldBe true
            state.update(listOf(keyboard), false) shouldBe null
            state.update(listOf(mouse), false) shouldBe false
        }

        "magnetic internal keyboard can become hidden without removing its ID" {
            val state = PhysicalKeyboardState()
            state.update(listOf(internalKeyboard), true) shouldBe false
            state.update(listOf(internalKeyboard), false) shouldBe true
            state.update(listOf(internalKeyboard), true) shouldBe false
        }

        "external keyboard ignores internal hidden state" {
            val state = PhysicalKeyboardState()
            state.update(listOf(keyboard), true) shouldBe true
            state.update(listOf(keyboard), false) shouldBe null
            state.update(emptyList(), true) shouldBe false
        }

        "initial connection present then disconnect and reconnect" {
            val state = PhysicalKeyboardState()
            state.update(listOf(keyboard), false) shouldBe true
            state.update(emptyList(), false) shouldBe false
            state.update(listOf(keyboard), false) shouldBe true
        }

        "an alphabetic device without keyboard source is ignored" {
            val state = PhysicalKeyboardState()
            state.update(listOf(KeyboardDevice(false, true, false, true)), false) shouldBe false
        }

        "connection alone preserves the virtual keyboard until physical typing starts" {
            virtualKeyboardAfterPhysicalEvent(true, PhysicalKeyboardEvent.CONNECTED) shouldBe true
            virtualKeyboardAfterPhysicalEvent(false, PhysicalKeyboardEvent.CONNECTED) shouldBe false
            virtualKeyboardAfterPhysicalEvent(true, PhysicalKeyboardEvent.TYPING) shouldBe false
        }

        "detaching after typing restores the virtual keyboard in the same editor" {
            val state = PhysicalKeyboardState()
            var virtualKeyboard = true
            state.update(listOf(keyboard), false) shouldBe true
            virtualKeyboard = virtualKeyboardAfterPhysicalEvent(virtualKeyboard, PhysicalKeyboardEvent.CONNECTED)
            virtualKeyboard shouldBe true
            virtualKeyboard = virtualKeyboardAfterPhysicalEvent(virtualKeyboard, PhysicalKeyboardEvent.TYPING)
            virtualKeyboard shouldBe false
            state.update(emptyList(), false) shouldBe false
            virtualKeyboardAfterPhysicalEvent(virtualKeyboard, PhysicalKeyboardEvent.DISCONNECTED) shouldBe true
        }

        "repeated detach and ordinary touch-only phone leave the virtual keyboard available" {
            virtualKeyboardAfterPhysicalEvent(false, PhysicalKeyboardEvent.DISCONNECTED) shouldBe true
            virtualKeyboardAfterPhysicalEvent(true, PhysicalKeyboardEvent.DISCONNECTED) shouldBe true
            val state = PhysicalKeyboardState()
            state.update(emptyList(), false) shouldBe false
            state.update(listOf(mouse, virtual, mediaKeys), false) shouldBe null
        }
    })
